package org.example.chessoverlay;
import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.*;

final class ArrowView extends View {
    List<Engine.Line> lines=Collections.emptyList(); final Paint p=new Paint(3); final boolean black;
    ArrowView(Context c,boolean b){super(c);black=b;}
    private int visual(int i){return black?63-i:i;}
    @Override protected void onDraw(Canvas c){super.onDraw(c);if(lines.isEmpty())return;float s=getWidth()/8f;int best=lines.get(0).cp;android.content.SharedPreferences prefs=getContext().getSharedPreferences("settings",0);
        for(int k=lines.size()-1;k>=0;k--){Engine.Line l=lines.get(k);int f=visual(Position.index(l.move,0)),t=visual(Position.index(l.move,2));float x=(f%8+.5f)*s,y=(f/8+.5f)*s,tx=(t%8+.5f)*s,ty=(t/8+.5f)*s;float dx=tx-x,dy=ty-y,len=(float)Math.hypot(dx,dy);if(len==0)continue;dx/=len;dy/=len;int loss=best-l.cp;p.setColor(k==0?prefs.getInt("best",0xff00e676):loss<=35?prefs.getInt("near",0xff00b0ff):prefs.getInt("ok",0xffffd600));p.setStrokeWidth(s*prefs.getInt("width",9)/100f);p.setStrokeCap(Paint.Cap.ROUND);p.setStyle(Paint.Style.FILL);c.drawLine(x,y,tx-dx*s*.22f,ty-dy*s*.22f,p);Path path=new Path();path.moveTo(tx,ty);path.lineTo(tx-dx*s*.28f-dy*s*.15f,ty-dy*s*.28f+dx*s*.15f);path.lineTo(tx-dx*s*.28f+dy*s*.15f,ty-dy*s*.28f-dx*s*.15f);path.close();c.drawPath(path,p);}
    }
}
