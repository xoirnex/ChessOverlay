package org.example.chessoverlay;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.hardware.display.*;
import android.media.*;
import android.media.projection.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;

public class OverlayService extends Service {
    private final Handler ui=new Handler(Looper.getMainLooper());
    private HandlerThread captureThread,analysisThread;
    private Handler capture,analysis;
    private MediaProjection projection; private VirtualDisplay display; private ImageReader reader;
    private WindowManager wm; private Button control,sideControl,turnControl; private LinearLayout panel; private ArrowView overlay;
    private volatile Rect boardRect;
    private volatile int generation=0,revision=0;
    private volatile boolean running,findRequested;
    private volatile long findAfter;
    private volatile boolean black,turnKnown,rootBlack;
    private volatile Boolean forcedOrientation;
    private String rootFen;
    private int badFrames=0;
    private String recoveryKey="";
    private int recoveryCount=0;
    private Recognizer recognizer; private int seenGeneration=-1;
    private Engine rules; private volatile Engine evaluator;
    private char[] board; private List<String> moves=new ArrayList<>(),legal=new ArrayList<>();
    private List<Candidate> paths=new ArrayList<>();
    private int pathsRevision=-1;
    private volatile List<Engine.Line> shown=Collections.emptyList();
    private long lastFrame,lastSearch;
    private String pending=""; private int pendingCount;
    private static final String STOP="org.example.chessoverlay.STOP";
    private static final class Candidate{
        final List<String> steps;final char[] board;
        Candidate(List<String> steps,char[] board){this.steps=steps;this.board=board;}
        String key(){return String.join(" ",steps);}
    }
    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent==null||STOP.equals(intent.getAction())){stopSelf();return START_NOT_STICKY;}
        if(running)return START_NOT_STICKY;
        running=true;wm=getSystemService(WindowManager.class);
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("capture","Chess Overlay",NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,OverlayService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE);
        startForeground(1,new Notification.Builder(this,"capture").setContentTitle("Chess Overlay Lab").setContentText("Тренировочный анализ").setSmallIcon(android.R.drawable.ic_menu_view).addAction(new Notification.Action.Builder(null,"Стоп",stop).build()).setOngoing(true).build());
        captureThread=new HandlerThread("board-capture");captureThread.start();capture=new Handler(captureThread.getLooper());
        analysisThread=new HandlerThread("stockfish-analysis");analysisThread.start();analysis=new Handler(analysisThread.getLooper());
        try{
            Intent data=intent.getParcelableExtra("data");
            projection=getSystemService(MediaProjectionManager.class).getMediaProjection(intent.getIntExtra("result",Activity.RESULT_CANCELED),data);
            projection.registerCallback(new MediaProjection.Callback(){@Override public void onStop(){stopSelf();}},ui);
            Rect bounds=wm.getMaximumWindowMetrics().getBounds();int w=bounds.width(),h=bounds.height();
            reader=ImageReader.newInstance(w,h,PixelFormat.RGBA_8888,3);
            display=projection.createVirtualDisplay("chess-board",w,h,getResources().getDisplayMetrics().densityDpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,reader.getSurface(),null,null);
            reader.setOnImageAvailableListener(this::onFrame,capture);addControl();
        }catch(Exception e){fail(e);}
        return START_NOT_STICKY;
    }
    private void fail(Exception e){ui.post(()->{if(!running)return;Toast.makeText(this,"Ошибка: "+e.getMessage(),Toast.LENGTH_LONG).show();stopSelf();});}
    private WindowManager.LayoutParams params(int w,int h,int flags){
        WindowManager.LayoutParams p=new WindowManager.LayoutParams(w,h,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,flags|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT);
        p.gravity=Gravity.TOP|Gravity.LEFT;return p;
    }
    private void addControl(){
        panel=new LinearLayout(this);panel.setOrientation(LinearLayout.HORIZONTAL);
        control=new Button(this);control.setText("Найти доску");control.setTextSize(11);
        sideControl=new Button(this);sideControl.setText("Цвет ↓");sideControl.setTextSize(11);
        turnControl=new Button(this);turnControl.setText("Чей ход?");turnControl.setTextSize(11);
        panel.addView(control);panel.addView(sideControl);panel.addView(turnControl);
        WindowManager.LayoutParams p=params(-2,-2,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);p.x=4;p.y=(int)(getResources().getDisplayMetrics().density*48);wm.addView(panel,p);
        control.setOnClickListener(v->select(null));control.setOnLongClickListener(v->{stopSelf();return true;});
        sideControl.setOnClickListener(v->select(!black));
        turnControl.setOnClickListener(v->{
            int gen=generation;
            if(capture!=null)capture.post(()->{try{
                if(!running||gen!=generation||boardRect==null||board==null)return;
                boolean next=turnKnown?!sideToMove():black;
                if(Position.validTurn(board,next)){setRoot(board,next,true);refresh(gen);}
            }catch(Exception e){fail(e);}});
        });
    }
    private void select(Boolean orientation){
        forcedOrientation=orientation;
        generation++;revision++;boardRect=null;shown=Collections.emptyList();
        if(overlay!=null){wm.removeView(overlay);overlay=null;}
        control.setText("Поиск…");panel.setVisibility(View.INVISIBLE);
        findAfter=SystemClock.uptimeMillis()+30;findRequested=true;
    }
    private Bitmap bitmap(Image im){
        Image.Plane p=im.getPlanes()[0];ByteBuffer buffer=p.getBuffer();int w=im.getWidth(),h=im.getHeight();int padded=p.getRowStride()/p.getPixelStride();
        Bitmap raw=Bitmap.createBitmap(padded,h,Bitmap.Config.ARGB_8888);buffer.rewind();
        if(buffer.remaining()>=raw.getByteCount()){raw.copyPixelsFromBuffer(buffer);Bitmap b=Bitmap.createBitmap(raw,0,0,w,h);if(b!=raw)raw.recycle();return b;}
        raw.recycle();int[] pixels=new int[w*h];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){int i=y*p.getRowStride()+x*p.getPixelStride();pixels[y*w+x]=((buffer.get(i+3)&255)<<24)|((buffer.get(i)&255)<<16)|((buffer.get(i+1)&255)<<8)|(buffer.get(i+2)&255);}
        return Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888);
    }
    private boolean sideToMove(){return rootBlack^(moves.size()%2==1);}
    private boolean myTurn(){return turnKnown&&sideToMove()==black;}
    private void setRoot(char[] p,boolean turn,boolean known){
        board=p.clone();moves=new ArrayList<>();rootBlack=turn;turnKnown=known;
        rootFen=Arrays.equals(board,Position.start())&&!turn?null:Position.fen(board,turn);
        pending="";pendingCount=0;badFrames=0;recoveryCount=0;recoveryKey="";pathsRevision=-1;paths.clear();
    }
    private void updateControl(int gen,String status){ui.post(()->{if(running&&generation==gen){
        panel.setVisibility(View.VISIBLE);control.setText(status);sideControl.setText(black?"Чёрные ↓":"Белые ↓");
        turnControl.setText(!turnKnown?"Чей ход?":myTurn()?"Мой ход":"Ход соперника");
    }});}
    private Boolean detectTurn(Bitmap b,char[] p){
        if(Arrays.equals(p,Position.start()))return false;
        Boolean t=recognizer.inferTurn(b,p);if(t!=null&&Position.validTurn(p,t))return t;
        boolean w=Position.validTurn(p,false),bl=Position.validTurn(p,true);
        if(w!=bl)return bl;return null;
    }
    private void clearArrows(int gen,int rev){
        ui.post(()->{if(!running||gen!=generation||rev!=revision)return;shown=Collections.emptyList();if(overlay!=null){overlay.lines=shown;overlay.invalidate();}});
    }
    private void onFrame(ImageReader ir){
        try(Image im=ir.acquireLatestImage()){
            if(im==null||!running)return;
            long now=SystemClock.uptimeMillis();
            boolean seeking=findRequested;Rect r=boardRect;int gen=generation;
            if(seeking&&now<findAfter||!seeking&&r==null||now-lastFrame<55)return;
            lastFrame=now;
            Bitmap b=bitmap(im);
            try{
                if(seeking){
                    BoardFinder.Result found=BoardFinder.find(b);
                    if(gen!=generation)return;
                    findRequested=false;
                    if(found==null){updateControl(gen,"Доска не найдена · повторить");return;}
                    android.content.SharedPreferences prefs=getSharedPreferences("board",MODE_PRIVATE);
                    Boolean inferred=BoardFinder.coordinateOrientation(b,found.rect);
                    boolean opening=new Recognizer(found.rect,found.black).looksLikeOpening(b);
                    if(opening&&forcedOrientation==null){
                        Recognizer w=new Recognizer(found.rect,false),bl=new Recognizer(found.rect,true);
                        String saved=prefs.getString("templates","");
                        if(w.importTemplates(saved)&&bl.importTemplates(saved)){
                            double a=Recognizer.cost(w.costs(b,Collections.emptyList()),Position.start());
                            double z=Recognizer.cost(bl.costs(b,Collections.emptyList()),Position.start());
                            if(Math.abs(a-z)>.025)inferred=z<a;
                        }
                    }
                    black=forcedOrientation!=null?forcedOrientation:inferred!=null?inferred:opening?found.black:prefs.getBoolean("black",found.black);
                    boardRect=found.rect;recognizer=new Recognizer(found.rect,black);
                    boolean loaded=recognizer.importTemplates(prefs.getString("templates",""));
                    if(opening){
                        recognizer.calibrate(b);loaded=true;
                        prefs.edit().putString("templates",recognizer.exportTemplates()).apply();
                    }
                    prefs.edit().putBoolean("black",black).apply();
                    if(!loaded){boardRect=null;updateControl(gen,"Сначала начальная доска");return;}
                    double[][] costs=recognizer.costs(b,Collections.emptyList());
                    char[] initial=opening?Position.start():Recognizer.decode(costs);
                    if(!Position.plausible(initial)){boardRect=null;updateControl(gen,"Не распознано · повторить");return;}
                    Boolean turn=detectTurn(b,initial);
                    setRoot(initial,turn==null?black:turn,turn!=null);
                    seenGeneration=gen;
                    if(rules==null)rules=new Engine(new File(getApplicationInfo().nativeLibraryDir,"libstockfish.so"));
                    refresh(gen);
                    updateControl(gen,"Найти доску");
                    return;
                }
                if(gen!=seenGeneration||r.left<0||r.top<0||r.right>b.getWidth()||r.bottom>b.getHeight())return;
                double[][] costs=recognizer.costs(b,shown);
                if(!turnKnown||legal.isEmpty()){recover(b,costs,gen);return;}
                track(b,costs,gen,now);
            }finally{b.recycle();}
        }catch(Exception e){if(running)fail(e);}
    }
    private void recover(Bitmap b,double[][] costs,int gen)throws IOException{
        if(!shown.isEmpty()){clearArrows(gen,revision);return;}
        char[] observed=Recognizer.decode(costs);
        if(!Position.plausible(observed)){recoveryCount=0;return;}
        Boolean turn=detectTurn(b,observed);
        if(turn==null&&Arrays.equals(observed,board)&&turnKnown)return;
        String key=new String(observed)+(turn==null?"?":turn?"b":"w");
        if(!key.equals(recoveryKey)){recoveryKey=key;recoveryCount=1;return;}
        if(++recoveryCount<2||gen!=generation)return;
        if(turn==null&&turnKnown&&Arrays.equals(observed,board))return;
        if(turn==null&& !turnKnown&&Arrays.equals(observed,board))return;
        setRoot(observed,turn==null?black:turn,turn!=null);refresh(gen);
        updateControl(gen,turn==null?"Уточни ход":"Найти доску");
    }
    private void track(Bitmap b,double[][] costs,int gen,long now)throws IOException{
        double current=Recognizer.cost(costs,board);
        Candidate best=null;double bestScore=Double.POSITIVE_INFINITY,next=Double.POSITIVE_INFINITY;
        List<Candidate> one=new ArrayList<>();
        for(String m:legal){
            Candidate c=new Candidate(Collections.singletonList(m),Position.apply(board,m));one.add(c);
            double s=Recognizer.cost(costs,c.board);
            if(s<bestScore){next=bestScore;bestScore=s;best=c;}else if(s<next)next=s;
        }
        // Try the next two legal plies when a frame appears to have skipped a reply.
        // Generate them from the exact game history, preserving castling and en passant.
        if(current>.012 && (current-bestScore>.009 || current>.035)){
            if(pathsRevision!=revision && now-lastSearch>=100){
                lastSearch=now;paths=new ArrayList<>();
                List<String> prefix=new ArrayList<>(moves);
                one.sort(Comparator.comparingDouble(c->Recognizer.cost(costs,c.board)));
                for(Candidate c:one.subList(0,Math.min(8,one.size()))){
                    if(!running||gen!=generation)return;
                    prefix.add(c.steps.get(0));
                    for(String m:rules.legal(rootFen,prefix))paths.add(new Candidate(Arrays.asList(c.steps.get(0),m),Position.apply(c.board,m)));
                    prefix.remove(prefix.size()-1);
                }
                pathsRevision=revision;
            }
            if(pathsRevision==revision){
                for(Candidate c:paths){
                    double s=Recognizer.cost(costs,c.board)+.006;
                    if(s<bestScore){next=bestScore;bestScore=s;best=c;}else if(s<next)next=s;
                }
            }
        }
        if(best!=null&&current-bestScore>.013&&next-bestScore>.0015){
            String key=best.key();
            if(key.equals(pending))pendingCount++;else{pending=key;pendingCount=1;}
            if((pendingCount>=2||current-bestScore>.045&&next-bestScore>.009)&&gen==generation){
                board=best.board;moves.addAll(best.steps);pending="";pendingCount=0;badFrames=0;refresh(gen);
                return;
            }
        }else{pending="";pendingCount=0;}
        double decoded=Recognizer.cost(costs,Recognizer.decode(costs));
        if(current-decoded>.036){
            if(++badFrames>=3){clearArrows(gen,revision);recover(b,costs,gen);}
        }else{badFrames=0;recoveryCount=0;}
    }
    private void refresh(int gen)throws IOException{
        int rev=++revision;pathsRevision=-1;paths.clear();
        clearArrows(gen,rev);
        legal=turnKnown?rules.legal(rootFen,moves):Collections.emptyList();
        updateControl(gen,turnKnown?"Найти доску":"Уточни ход");
        if(!myTurn()||legal.isEmpty())return;
        List<String> history=new ArrayList<>(moves);String base=rootFen;Rect r=new Rect(boardRect);boolean bottomBlack=black;
        analysis.removeCallbacksAndMessages(null);
        analysis.post(()->{
            try{
                if(!running||gen!=generation||rev!=revision)return;
                if(evaluator==null)evaluator=new Engine(new File(getApplicationInfo().nativeLibraryDir,"libstockfish.so"));
                if(!running||gen!=generation||rev!=revision)return;
                List<Engine.Line> all=evaluator.analyze(base,history);List<Engine.Line> selected=new ArrayList<>();
                if(!all.isEmpty()){
                    Engine.Line best=all.get(0);selected.add(best);boolean near=false,medium=false;
                    for(int i=1;i<all.size();i++){Engine.Line l=all.get(i);int delta=best.cp-l.cp;if(!near&&delta<=35){selected.add(l);near=true;}else if(!medium&&delta>35&&delta<=120){selected.add(l);medium=true;}}
                }
                final List<Engine.Line> lines=Collections.unmodifiableList(selected);
                ui.post(()->{
                    if(!running||gen!=generation||rev!=revision)return;
                    if(overlay==null){
                        overlay=new ArrowView(this,bottomBlack);WindowManager.LayoutParams p=params(r.width(),r.height(),WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
                        p.x=r.left;p.y=r.top;p.alpha=.65f;wm.addView(overlay,p);
                    }
                    shown=lines;overlay.lines=lines;overlay.invalidate();
                });
            }catch(Exception e){if(running)fail(e);}
        });
    }
    @Override public void onDestroy(){
        running=false;generation++;revision++;
        if(reader!=null)reader.setOnImageAvailableListener(null,null);
        if(display!=null)display.release();if(projection!=null)projection.stop();if(reader!=null)reader.close();
        if(capture!=null)capture.removeCallbacksAndMessages(null);if(analysis!=null)analysis.removeCallbacksAndMessages(null);
        if(rules!=null)rules.close();if(evaluator!=null)evaluator.close();
        if(captureThread!=null)captureThread.quitSafely();if(analysisThread!=null)analysisThread.quitSafely();
        if(overlay!=null)wm.removeView(overlay);if(panel!=null)wm.removeView(panel);super.onDestroy();
    }
}
