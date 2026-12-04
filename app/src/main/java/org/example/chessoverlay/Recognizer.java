package org.example.chessoverlay;
import android.graphics.Bitmap;
import android.graphics.Rect;
import java.util.*;

final class Recognizer {
    private static final int N=14;
    private static final String PIECES=".PNBRQKpnbrqk";
    private final Map<Character,List<double[]>> templates=new HashMap<>();
    final Rect rect; final boolean black;
    Recognizer(Rect r,boolean black){rect=new Rect(r);this.black=black;}
    private int visual(int i){return black?63-i:i;}
    private int pix(Bitmap b,double x,double y){return b.getPixel(Math.max(0,Math.min(b.getWidth()-1,(int)x)),Math.max(0,Math.min(b.getHeight()-1,(int)y)));}
    private double[] feature(Bitmap b,int i){
        int v=visual(i);double w=rect.width()/8.0,x=rect.left+(v%8)*w,y=rect.top+(v/8)*w;
        int[] corners={pix(b,x+w*.12,y+w*.12),pix(b,x+w*.88,y+w*.12),pix(b,x+w*.12,y+w*.88),pix(b,x+w*.88,y+w*.88)};
        double[] base=new double[3];
        for(int ch=0;ch<3;ch++){
            int shift=16-8*ch;int[] vals=new int[4];for(int j=0;j<4;j++)vals[j]=(corners[j]>>shift)&255;
            Arrays.sort(vals);base[ch]=(vals[1]+vals[2])/2.;
        }
        double[] a=new double[N*N*3];
        for(int row=0;row<N;row++)for(int col=0;col<N;col++){
            int p=pix(b,x+w*(.10+.8*(col+.5)/N),y+w*(.10+.8*(row+.5)/N));int k=(row*N+col)*3;
            a[k]=(((p>>16)&255)-base[0])/255.0;a[k+1]=(((p>>8)&255)-base[1])/255.0;a[k+2]=((p&255)-base[2])/255.0;
        }
        return a;
    }
    private double energy(double[] f){double e=0;for(double v:f)e+=v*v;return Math.sqrt(e/f.length);}
    void calibrate(Bitmap b){
        templates.clear();char[] start=Position.start();Map<Character,List<double[]>> fallback=new HashMap<>();
        for(int i=0;i<64;i++){
            char p=start[i];double[] f=feature(b,i);double e=energy(f);
            fallback.computeIfAbsent(p,k->new ArrayList<>()).add(f);
            // Do not learn a vacant starting square as a pawn/knight template,
            // or an occupied destination as an empty template after a quick opening move.
            if(p=='.'?e<.035:e>.025)templates.computeIfAbsent(p,k->new ArrayList<>()).add(f);
        }
        templates.computeIfAbsent('.',k->new ArrayList<>()).add(new double[N*N*3]);
        for(char p:PIECES.toCharArray())if(!templates.containsKey(p))templates.put(p,fallback.get(p));
    }
    void learnConfirmed(Bitmap frame,char[] labels){
        // Keep built-ins for pieces absent from the position (including promotions).
        for(int i=0;i<64;i++){
            List<double[]> list=templates.get(labels[i]);
            if(list.size()<48)list.add(feature(frame,i));
        }
    }
    void loadBuiltins(android.content.Context context, Bitmap frame) throws java.io.IOException {
        // Composite the reference sprites over this board's two actual square colours.
        Bitmap tile=Bitmap.createBitmap(128,128,Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas=new android.graphics.Canvas(tile);
        Recognizer sampler=new Recognizer(new Rect(0,0,1024,1024),false);
        android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
        double cell=rect.width()/8.;
        templates.computeIfAbsent('.',k->new ArrayList<>()).add(new double[N*N*3]);
        for(char piece:PIECES.substring(1).toCharArray()){
            String name=(Character.isUpperCase(piece)?"w":"b")+Character.toUpperCase(piece);
            try(java.io.InputStream input=context.getAssets().open("pieces/"+name+".png")){
                Bitmap sprite=android.graphics.BitmapFactory.decodeStream(input);
                for(int parity=0;parity<2;parity++){
                    int[] samples=new int[32];int n=0;
                    for(int i=0;i<64;i++)if(((i%8+i/8)&1)==parity)
                        samples[n++]=pix(frame,rect.left+(i%8+.12)*cell,rect.top+(i/8+.12)*cell);
                    Arrays.sort(samples);
                    for(int inset:new int[]{0,5}){
                        canvas.drawColor(samples[16]);
                        canvas.drawBitmap(sprite,null,new Rect(inset,inset,128-inset,128-inset),paint);
                        templates.computeIfAbsent(piece,k->new ArrayList<>()).add(sampler.feature(tile,0));
                    }
                }
                sprite.recycle();
            }
        }
        tile.recycle();
    }
    static boolean visiblePath(double[][] costs,char[] board,String move){
        int from=Position.index(move,0),to=Position.index(move,2);
        char p=Character.toLowerCase(board[from]);
        if(!consistent(costs[from],board[from]) || !consistent(costs[to],board[to]))return false;
        int dx=to%8-from%8,dy=to/8-from/8;
        if(p=='n')return Math.abs(dx*dy)==2;
        if(dx!=0 && dy!=0 && Math.abs(dx)!=Math.abs(dy))return false;
        int step=Integer.signum(dx)+8*Integer.signum(dy);
        if(step==0)return false;
        for(int i=from+step;i!=to;i+=step)
            if(board[i]!='.' || !consistent(costs[i],'.'))return false;
        return true;
    }
    private static boolean consistent(double[] costs,char expected){
        int id=PIECES.indexOf(expected);
        if(id<0 || costs[id]>.038)return false;
        double other=Double.POSITIVE_INFINITY;
        for(int i=0;i<costs.length;i++)if(i!=id)other=Math.min(other,costs[i]);
        return other-costs[id]>.0008;
    }
    String exportTemplates(){
        try{
            java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
            java.io.DataOutputStream out=new java.io.DataOutputStream(bytes);
            for(char p:PIECES.toCharArray()){
                List<double[]> list=templates.get(p);out.writeInt(list.size());
                for(double[] t:list)for(double v:t)out.writeFloat((float)v);
            }
            out.close();return android.util.Base64.encodeToString(bytes.toByteArray(),android.util.Base64.NO_WRAP);
        }catch(Exception e){return "";}
    }
    boolean importTemplates(String data){
        try{
            java.io.DataInputStream in=new java.io.DataInputStream(new java.io.ByteArrayInputStream(android.util.Base64.decode(data,android.util.Base64.DEFAULT)));
            Map<Character,List<double[]>> loaded=new HashMap<>();
            for(char p:PIECES.toCharArray()){
                int n=in.readInt();if(n<1||n>64)return false;List<double[]> list=new ArrayList<>();
                for(int j=0;j<n;j++){double[] t=new double[N*N*3];for(int k=0;k<t.length;k++){t[k]=in.readFloat();if(!Double.isFinite(t[k]))return false;}list.add(t);}
                loaded.put(p,list);
            }
            templates.clear();templates.putAll(loaded);return true;
        }catch(Exception e){return false;}
    }
    boolean looksLikeOpening(Bitmap b){
        char[] expected=Position.start();int missing=0,extra=0;
        for(int i=0;i<64;i++){double e=energy(feature(b,i));if(expected[i]=='.'&&e>.065)extra++;if(expected[i]!='.'&&e<.045)missing++;}
        return missing==0&&extra==0;
    }
    Boolean inferTurn(Bitmap b,char[] pieces){
        double cell=rect.width()/8.;double[][] colors=new double[64][3];
        for(int i=0;i<64;i++){
            int v=visual(i);double x=rect.left+v%8*cell,y=rect.top+v/8*cell;
            for(double dy:new double[]{.10,.88})for(double dx:new double[]{.10,.88}){
                int p=pix(b,x+dx*cell,y+dy*cell);
                for(int ch=0;ch<3;ch++)colors[i][ch]+=((p>>(16-8*ch))&255)/4.;
            }
        }
        double[][] base=new double[2][3];
        for(int parity=0;parity<2;parity++)for(int ch=0;ch<3;ch++){
            double[] values=new double[32];int n=0;
            for(int i=0;i<64;i++)if(((i%8+i/8)&1)==parity)values[n++]=colors[i][ch];
            Arrays.sort(values);base[parity][ch]=(values[15]+values[16])/2.;
        }
        double[] d=new double[64];Integer[] order=new Integer[64];
        for(int i=0;i<64;i++){order[i]=i;int p=(i%8+i/8)&1;for(int ch=0;ch<3;ch++)d[i]+=Math.pow(colors[i][ch]-base[p][ch],2);d[i]=Math.sqrt(d[i]);}
        Arrays.sort(order,(i,j)->Double.compare(d[j],d[i]));
        int a=order[0],z=order[1];
        if(d[z]<24||d[order[2]]>d[z]*.82)return null;
        if((pieces[a]=='.')==(pieces[z]=='.'))return null;
        char moved=pieces[a]=='.'?pieces[z]:pieces[a];
        return Character.isUpperCase(moved);
    }
    static char[] decode(double[][] c){
        char[] b=new char[64];
        for(int i=0;i<64;i++){int best=0;for(int j=1;j<PIECES.length();j++)if(c[i][j]<c[i][best])best=j;b[i]=PIECES.charAt(best);}
        return b;
    }
    private boolean[] mask(int i,List<Engine.Line> arrows){
        boolean[] valid=new boolean[N*N];Arrays.fill(valid,true);int v=visual(i);
        for(Engine.Line l:arrows){int f=visual(Position.index(l.move,0)),t=visual(Position.index(l.move,2));
            double x1=f%8+.5,y1=f/8+.5,x2=t%8+.5,y2=t/8+.5,dx=x2-x1,dy=y2-y1;
            if(dx==0&&dy==0)continue;
            for(int r=0;r<N;r++)for(int c=0;c<N;c++){
                double x=v%8+.10+.8*(c+.5)/N,y=v/8+.10+.8*(r+.5)/N;
                double u=Math.max(0,Math.min(1,((x-x1)*dx+(y-y1)*dy)/(dx*dx+dy*dy)));
                if(Math.hypot(x-x1-u*dx,y-y1-u*dy)<.10||Math.hypot(x-x2,y-y2)<.29)valid[r*N+c]=false;
            }
        }
        return valid;
    }
    double[][] costs(Bitmap b,List<Engine.Line> arrows){
        double[][] cost=new double[64][PIECES.length()];
        for(int i=0;i<64;i++){
            double[] f=feature(b,i);boolean[] valid=mask(i,arrows);int samples=0;for(boolean a:valid)if(a)samples++;
            if(samples<N*N/4){Arrays.fill(cost[i],0);continue;}
            for(int j=0;j<PIECES.length();j++){
                double best=Double.POSITIVE_INFINITY;
                for(double[] t:templates.get(PIECES.charAt(j))){double sum=0;int n=0;
                    for(int k=0;k<f.length;k++)if(valid[k/3]){double d=f[k]-t[k];sum+=d*d;n++;}
                    if(n>0)best=Math.min(best,sum/n);
                }
                cost[i][j]=best;
            }
        }
        return cost;
    }
    static double cost(double[][] c,char[] b){double s=0;for(int i=0;i<64;i++)s+=c[i][PIECES.indexOf(b[i])];return s;}
}
