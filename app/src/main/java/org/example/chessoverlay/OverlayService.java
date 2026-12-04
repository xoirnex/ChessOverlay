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
    private WindowManager wm; private Button control; private ArrowView overlay;
    private volatile Rect boardRect;
    private volatile int generation=0,revision=0;
    private volatile boolean running,findRequested;
    private volatile long findAfter;
    private boolean black;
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
        control=new Button(this);control.setText("Найти доску");control.setTextSize(12);
        WindowManager.LayoutParams p=params(-2,-2,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);p.x=4;p.y=(int)(getResources().getDisplayMetrics().density*48);wm.addView(control,p);
        control.setOnClickListener(v->select());control.setOnLongClickListener(v->{stopSelf();return true;});
    }
    private void select(){
        generation++;revision++;boardRect=null;shown=Collections.emptyList();
        if(overlay!=null){wm.removeView(overlay);overlay=null;}
        control.setText("Поиск доски…");control.setVisibility(View.INVISIBLE);
        findAfter=SystemClock.uptimeMillis()+200;findRequested=true;
    }
    private Bitmap bitmap(Image im){
        Image.Plane p=im.getPlanes()[0];ByteBuffer buffer=p.getBuffer();int w=im.getWidth(),h=im.getHeight();int padded=p.getRowStride()/p.getPixelStride();
        Bitmap raw=Bitmap.createBitmap(padded,h,Bitmap.Config.ARGB_8888);buffer.rewind();
        if(buffer.remaining()>=raw.getByteCount()){raw.copyPixelsFromBuffer(buffer);Bitmap b=Bitmap.createBitmap(raw,0,0,w,h);if(b!=raw)raw.recycle();return b;}
        raw.recycle();int[] pixels=new int[w*h];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){int i=y*p.getRowStride()+x*p.getPixelStride();pixels[y*w+x]=((buffer.get(i+3)&255)<<24)|((buffer.get(i)&255)<<16)|((buffer.get(i+1)&255)<<8)|(buffer.get(i+2)&255);}
        return Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888);
    }
    private boolean myTurn(){return (moves.size()%2==1)==black;}
    private void updateControl(int gen,String status){ui.post(()->{if(running&&generation==gen){control.setVisibility(View.VISIBLE);control.setText(status);}});}
    private void clearArrows(int gen,int rev){
        ui.post(()->{if(!running||gen!=generation||rev!=revision)return;shown=Collections.emptyList();if(overlay!=null){overlay.lines=shown;overlay.invalidate();}});
    }
    private void onFrame(ImageReader ir){
        try(Image im=ir.acquireLatestImage()){
            if(im==null||!running)return;
            long now=SystemClock.uptimeMillis();
            boolean seeking=findRequested;Rect r=boardRect;int gen=generation;
            if(seeking&&now<findAfter||!seeking&&r==null||now-lastFrame<100)return;
            lastFrame=now;
            Bitmap b=bitmap(im);
            try{
                if(seeking){
                    BoardFinder.Result found=BoardFinder.find(b);
                    if(gen!=generation)return;
                    findRequested=false;
                    if(found==null){updateControl(gen,"Доска не найдена · повторить");return;}
                    black=found.black;boardRect=found.rect;
                    recognizer=new Recognizer(found.rect,black);recognizer.calibrate(b);
                    board=Position.start();moves=new ArrayList<>();pendingCount=0;pending="";seenGeneration=gen;
                    pathsRevision=-1;paths.clear();
                    if(rules==null)rules=new Engine(new File(getApplicationInfo().nativeLibraryDir,"libstockfish.so"));
                    refresh(gen);
                    updateControl(gen,black?"Чёрные ↓ · новая партия":"Белые ↓ · новая партия");
                    return;
                }
                if(gen!=seenGeneration||r.left<0||r.top<0||r.right>b.getWidth()||r.bottom>b.getHeight()||legal.isEmpty())return;
                double[][] costs=recognizer.costs(b,shown);
                track(costs,gen,now);
            }finally{b.recycle();}
        }catch(Exception e){if(running)fail(e);}
    }
    private void track(double[][] costs,int gen,long now)throws IOException{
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
                for(Candidate c:one){
                    if(!running||gen!=generation)return;
                    prefix.add(c.steps.get(0));
                    for(String m:rules.legal(prefix))paths.add(new Candidate(Arrays.asList(c.steps.get(0),m),Position.apply(c.board,m)));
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
            if(pendingCount>=2&&gen==generation){
                board=best.board;moves.addAll(best.steps);pending="";pendingCount=0;refresh(gen);
            }
        }else{pending="";pendingCount=0;}
    }
    private void refresh(int gen)throws IOException{
        int rev=++revision;pathsRevision=-1;paths.clear();
        clearArrows(gen,rev);
        legal=rules.legal(moves);
        if(!myTurn()||legal.isEmpty())return;
        List<String> history=new ArrayList<>(moves);Rect r=new Rect(boardRect);boolean bottomBlack=black;
        analysis.removeCallbacksAndMessages(null);
        analysis.post(()->{
            try{
                if(!running||gen!=generation||rev!=revision)return;
                if(evaluator==null)evaluator=new Engine(new File(getApplicationInfo().nativeLibraryDir,"libstockfish.so"));
                if(!running||gen!=generation||rev!=revision)return;
                List<Engine.Line> all=evaluator.analyze(history);List<Engine.Line> selected=new ArrayList<>();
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
        if(overlay!=null)wm.removeView(overlay);if(control!=null)wm.removeView(control);super.onDestroy();
    }
}
