package org.example.chessoverlay;

import android.content.Context;
import android.graphics.*;
import java.util.*;

final class BoardChecks {
    static void check(boolean value,String message){
        if(!value)throw new AssertionError(message);
    }
    static void run(Context context) throws Exception {
        char[] mid=Position.start();
        for(String move:"e2e4 e7e5 g1f3 b8c6 f1c4 g8f6".split(" "))mid=Position.apply(mid,move);
        for(boolean flip:new boolean[]{false,true}){
            final int size=80;
            Rect grid=new Rect(0,152,640,792);
            Bitmap screenshot=Bitmap.createBitmap(640,1056,Bitmap.Config.ARGB_8888);
            Canvas canvas=new Canvas(screenshot);
            Paint pen=new Paint(Paint.FILTER_BITMAP_FLAG);
            for(int i=0;i<64;i++){
                int v=flip?63-i:i,x=(v%8)*size,y=152+(v/8)*size;
                Rect square=new Rect(x,y,x+size,y+size);
                pen.setColor(((v/8+v%8)%2==0)?0xffeeddbb:0xff9a7755);
                if(i==Position.index("g8",0)||i==Position.index("f6",0))pen.setColor(0xffc7cf69);
                canvas.drawRect(square,pen);
                if(mid[i]!='.'){
                    String file=(Character.isUpperCase(mid[i])?"w":"b")+Character.toUpperCase(mid[i])+".png";
                    try(java.io.InputStream input=context.getAssets().open("pieces/"+file)){
                        Bitmap piece=BitmapFactory.decodeStream(input);pen.setColor(-1);
                        canvas.drawBitmap(piece,null,square,pen);piece.recycle();
                    }
                }
            }
            Paint coordinates=new Paint(Paint.ANTI_ALIAS_FLAG);
            coordinates.setColor(0xff333333);coordinates.setTextSize(15);
            for(int file=0;file<8;file++){
                char label=(char)(flip?'h'-file:'a'+file);
                canvas.drawText(String.valueOf(label),file*size+64,grid.bottom-3,coordinates);
            }
            check(Boolean.valueOf(flip).equals(BoardFinder.coordinateOrientation(screenshot,grid)),"coordinate orientation "+flip);
            Recognizer turnReader=new Recognizer(grid,flip);
            check(Boolean.FALSE.equals(turnReader.inferTurn(screenshot,mid)),"white to move after ...Nf6");
            BoardFinder.Result result=BoardFinder.find(screenshot);
            check(result!=null,"missing board");
            check(Math.abs(result.rect.top-grid.top)<=6&&Math.abs(result.rect.width()-grid.width())<=6,"board boundary "+result.rect);
            Recognizer recognizer=new Recognizer(result.rect,flip);recognizer.loadBuiltins(context,screenshot);
            double[][] evidence=recognizer.costs(screenshot,Collections.emptyList());
            check(Arrays.equals(mid,Recognizer.decode(evidence)),"midgame "+result.rect+" flip="+flip+": "+new String(Recognizer.decode(evidence)));
            check(!Recognizer.visiblePath(evidence,mid,"a1a5"),"rook through a2");
            check(!Recognizer.visiblePath(evidence,mid,"d1h5"),"queen through f3");
            check(!Recognizer.visiblePath(evidence,mid,"c1h6"),"bishop through d2");
            check(Recognizer.visiblePath(evidence,mid,"b1c3"),"legal knight jump");
            check(Recognizer.visiblePath(evidence,mid,"c4b5"),"clear diagonal");
            // Engine snapshot has lost a pawn. The physical board still shows it.
            char[] faulty=mid.clone();faulty[Position.index("a2",0)]='.';
            check(!Recognizer.visiblePath(evidence,faulty,"a1a5"),"unmodelled blocker");
            screenshot.recycle();
        }
    }
}
