package org.example.chessoverlay;
import android.graphics.*;
import java.util.*;

final class BoardFinder {
    static final class Result { final Rect rect; final boolean black; Result(Rect r,boolean b){rect=r;black=b;} }
    static int pixel(Bitmap b,double x,double y){return b.getPixel(Math.max(0,Math.min(b.getWidth()-1,(int)x)),Math.max(0,Math.min(b.getHeight()-1,(int)y)));}
    static double luma(int p){return .299*((p>>16)&255)+.587*((p>>8)&255)+.114*(p&255);}
    private static double score(Bitmap b,int x,int y,int size,boolean full){
        int n=full?8:4; double[] sum=new double[6], sq=new double[2];int[] count=new int[2];
        for(int i=0;i<n;i++)for(int j=0;j<n;j++){
            int row=full?i:(i*2+(j%2)), col=full?j:(j*2+(i%2));
            // Coarse samples must include both square colors.
            if(!full){row=i*2+(i%2);col=j*2;}
            int p=pixel(b,x+(col+.15)*size/8.,y+(row+.15)*size/8.);
            int a=(row+col)&1,k=a*3;double r=(p>>16)&255,g=(p>>8)&255,bl=p&255;
            sum[k]+=r;sum[k+1]+=g;sum[k+2]+=bl;sq[a]+=r*r+g*g+bl*bl;count[a]++;
        }
        double dist=0,noise=0;
        for(int a=0;a<2;a++){if(count[a]==0)return -1;int k=a*3;double mag=0;for(int j=0;j<3;j++){sum[k+j]/=count[a];mag+=sum[k+j]*sum[k+j];}noise+=Math.max(0,sq[a]/count[a]-mag);}
        for(int j=0;j<3;j++)dist+=Math.pow(sum[j]-sum[j+3],2);
        // Penalize texture and incorrect grid alignment.
        return Math.sqrt(dist)-1.9*Math.sqrt(noise);
    }
    private static final class C {int x,y,s;double v;C(int x,int y,int s,double v){this.x=x;this.y=y;this.s=s;this.v=v;}}
    static Result find(Bitmap original){
        float factor=Math.min(1f,192f/original.getWidth());
        Bitmap small=Bitmap.createScaledBitmap(original,Math.round(original.getWidth()*factor),Math.round(original.getHeight()*factor),true);
        int w=small.getWidth(),h=small.getHeight();PriorityQueue<C> best=new PriorityQueue<>(Comparator.comparingDouble(c->c.v));
        try{
            int lo=Math.max(56,(int)(w*.55)),hi=Math.min(w,h);
            for(int s=hi;s>=lo;s-=4)for(int x=0;x<=w-s;x+=3)for(int y=0;y<=h-s;y+=3){
                double v=score(small,x,y,s,false);
                if(v>10&&(best.size()<28||v>best.peek().v)){best.offer(new C(x,y,s,v));if(best.size()>28)best.poll();}
            }
            if(best.isEmpty())return null;
            C winner=null;
            for(C c:best)for(int s=Math.max(lo,c.s-4);s<=Math.min(hi,c.s+4);s++)for(int x=Math.max(0,c.x-4);x<=Math.min(w-s,c.x+4);x++)for(int y=Math.max(0,c.y-4);y<=Math.min(h-s,c.y+4);y++){
                double v=score(small,x,y,s,true);
                if(winner==null||v>winner.v)winner=new C(x,y,s,v);
            }
            if(winner==null||winner.v<14)return null;
            int x=Math.round(winner.x/factor),y=Math.round(winner.y/factor),s=Math.round(winner.s/factor);
            s=Math.min(s,Math.min(original.getWidth()-x,original.getHeight()-y));
            if(s<160)return null;
            Rect r=refine(original,x,y,s,Math.max(3,(int)Math.ceil(2/factor)));
            return new Result(r,blackBelow(original,r));
        } finally {if(small!=original)small.recycle();}
    }
    private static double distance(int a,int b){
        int r=((a>>16)&255)-((b>>16)&255),g=((a>>8)&255)-((b>>8)&255),bl=(a&255)-(b&255);
        return Math.sqrt(r*r+g*g+bl*bl);
    }
    private static double edges(Bitmap b,int x,int y,int size){
        double cell=size/8.,d=Math.max(1.2,cell*.027),sum=0;
        for(int i=1;i<8;i++)for(int j=2;j<=5;j++){
            double bx=x+i*cell,by=y+(j+.18)*cell;
            sum+=distance(pixel(b,bx-d,by),pixel(b,bx+d,by));
            double xx=x+(j+.79)*cell,yy=y+i*cell;
            sum+=distance(pixel(b,xx,yy-d),pixel(b,xx,yy+d));
        }
        return sum/56.;
    }
    private static Rect refine(Bitmap b,int x,int y,int size,int margin){
        int bx=x,by=y,bs=size;double best=edges(b,x,y,size);
        int step=Math.max(1,margin/6);
        for(int s=Math.max(160,size-margin);s<=Math.min(Math.min(b.getWidth(),b.getHeight()),size+margin);s+=step)
            for(int xx=Math.max(0,x-margin);xx<=Math.min(b.getWidth()-s,x+margin);xx+=step)
                for(int yy=Math.max(0,y-margin);yy<=Math.min(b.getHeight()-s,y+margin);yy+=step){
                    double v=edges(b,xx,yy,s)-.015*(Math.abs(x-xx)+Math.abs(y-yy)+Math.abs(size-s));
                    if(v>best){best=v;bx=xx;by=yy;bs=s;}
                }
        return new Rect(bx,by,bx+bs,by+bs);
    }
    static boolean blackBelow(Bitmap b,Rect r){
        double[] side=new double[2];int[] num=new int[2];double s=r.width()/8.;
        for(int row:new int[]{0,1,6,7})for(int col=0;col<8;col++){
            double x=r.left+col*s,y=r.top+row*s;
            double bg=(luma(pixel(b,x+s*.12,y+s*.12))+luma(pixel(b,x+s*.87,y+s*.12))+luma(pixel(b,x+s*.87,y+s*.87)))/3;
            int a=row<2?0:1;
            for(double dy:new double[]{.42,.50,.58,.66})for(double dx:new double[]{.43,.50,.57}){
                double d=luma(pixel(b,x+s*dx,y+s*dy))-bg;
                if(Math.abs(d)>18){side[a]+=d;num[a]++;}
            }
        }
        return side[1]/Math.max(1,num[1])<side[0]/Math.max(1,num[0]);
    }
}
