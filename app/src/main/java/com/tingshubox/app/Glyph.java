package com.tingshubox.app;

import android.content.Context;
import android.graphics.*;
import android.view.View;

final class Glyph extends View {
    static final int HOME=0,SHELF=1,HISTORY=2,LOCAL=3,PLAY=4,PAUSE=5,PREV=6,NEXT=7,BACK=8,SEARCH=9,CLEAR=10,REFRESH=11,TOPICS=12;
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private int icon;
    Glyph(Context c,int icon,int color,String name) {
        super(c);
        this.icon=icon;
        setContentDescription(name);
        pen.setStrokeWidth(1.9f);
        pen.setStrokeJoin(Paint.Join.ROUND);
        pen.setStrokeCap(Paint.Cap.ROUND);
        pen.setColor(color);
    }
    void recolor(int color) { pen.setColor(color); invalidate(); }
    void playing(boolean active) {
        int newIcon=active?PAUSE:PLAY;
        if(icon==newIcon)return;
        icon=newIcon;
        setContentDescription(active?"暂停":"播放"); invalidate();
    }
    private void line(Canvas c,float...xy) {
        Path path=new Path();
        path.moveTo(xy[0],xy[1]);
        for(int i=2;i<xy.length;i+=2)path.lineTo(xy[i],xy[i+1]);
        c.drawPath(path,pen);
    }
    @Override protected void onDraw(Canvas c) {
        float s=Math.min(Math.min(getWidth(),getHeight())/24f,getResources().getDisplayMetrics().density);
        c.translate(getWidth()/2f-12*s,getHeight()/2f-12*s);
        c.scale(s,s);
        pen.setStyle(Paint.Style.STROKE);
        switch(icon) {
            case HOME: line(c,3,10,12,3,21,10,21,20,15,20,15,14,9,14,9,20,3,20,3,10); break;
            case SHELF:
                c.drawRoundRect(3,4,8,20,1,1,pen);
                line(c,11,5,11,20);
                line(c,14,6,18,5,21,19,17,20,14,6); break;
            case HISTORY: c.drawArc(3,3,21,21,-150,317,false,pen);
                line(c,3,3.5f,3,8,7.5f,8); line(c,12,7,12,12,16,14); break;
            case LOCAL: line(c,2,7,2,5,9,5,11,8,22,8,22,19,2,19,2,7); break;
            case PREV: case NEXT:
                if(icon==PREV)c.scale(-1,1,12,12);
                line(c,18,6,18,18);
                pen.setStyle(Paint.Style.FILL);line(c,6,5,16,12,6,19);break;
            case PLAY: pen.setStyle(Paint.Style.FILL);line(c,6,3,21,12,6,21);break;
            case PAUSE: pen.setStyle(Paint.Style.FILL);c.drawRoundRect(5,4,10,20,1,1,pen);c.drawRoundRect(14,4,19,20,1,1,pen);break;
            case BACK:line(c,11,5,4,12,11,19);line(c,4,12,21,12);break;
            case SEARCH:c.drawCircle(10,10,6.8f,pen);line(c,15,15,21,21);break;
            case CLEAR:line(c,6,6,18,18);line(c,18,6,6,18);break;
            case TOPICS:
                for(int y=5;y<=19;y+=7){line(c,3,y,4,y);line(c,8,y,21,y);}
                break;
            case REFRESH:c.drawArc(4,4,20,20,-40,290,false,pen);line(c,20,4,20,9,15,9);break;
        }
    }
}
