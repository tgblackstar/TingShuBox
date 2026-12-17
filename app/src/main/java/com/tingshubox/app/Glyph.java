package com.tingshubox.app;

import android.content.Context;
import android.graphics.*;
import android.view.View;

final class Glyph extends View {
    static final int HOME=0,SHELF=1,HISTORY=2,LOCAL=3,PLAY=4,PAUSE=5,PREV=6,NEXT=7,BACK=8,SEARCH=9,CLEAR=10,REFRESH=11,TOPICS=12,ADD=13,DOWNLOAD=14,MORE=15,GEAR=16,SHARE=17,USER=18,EDIT=19,INFO=20,CHATS=21,TRASH=22,STAR=23,QUEUE=24;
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
        int w=getWidth()-getPaddingLeft()-getPaddingRight();
        int h=getHeight()-getPaddingTop()-getPaddingBottom();
        if(w<=0||h<=0)return;
        float s=Math.min(Math.min(w,h)/24f,getResources().getDisplayMetrics().density);
        c.translate(getPaddingLeft()+w/2f-12*s,getPaddingTop()+h/2f-12*s);
        c.scale(s,s);
        pen.setStyle(Paint.Style.STROKE);
        switch(icon) {
            case HOME: pen.setStyle(Paint.Style.FILL);line(c,1,11,12,1,23,11,20,11,20,21,14,21,14,14,10,14,10,21,4,21,4,11);break;
            case SHELF:for(int x:new int[]{3,14})for(int y:new int[]{3,14})c.drawRect(x,y,x+7,y+7,pen);break;
            case ADD:line(c,5,12,19,12);line(c,12,5,12,19);break;
            case DOWNLOAD:line(c,12,3,12,15);line(c,7,10,12,15,17,10);line(c,4,16,4,20,20,20,20,16);break;
            case MORE:pen.setStyle(Paint.Style.FILL);for(int y=5;y<=19;y+=7)c.drawCircle(12,y,2,pen);break;
            case GEAR:c.drawCircle(12,12,3,pen);c.drawCircle(12,12,8,pen);for(int i=0;i<8;i++){line(c,12,2,12,4);c.rotate(45,12,12);}break;
            case SHARE:line(c,18,5,5,12,18,19);pen.setStyle(Paint.Style.FILL);c.drawCircle(5,12,3,pen);c.drawCircle(18,5,3,pen);c.drawCircle(18,19,3,pen);break;
            case USER:pen.setStyle(Paint.Style.FILL);c.drawCircle(12,6,5,pen);c.drawRoundRect(2,13,22,22,5,5,pen);break;
            case EDIT:pen.setStyle(Paint.Style.FILL);line(c,3,17,17,3,21,7,7,21,3,21);break;
            case INFO:c.drawCircle(12,12,9,pen);line(c,12,11,12,17);c.drawPoint(12,7,pen);break;
            case CHATS:line(c,2,17,2,3,17,3,17,13,6,13,2,17);line(c,21,7,21,21,17,17,8,17);break;
            case TRASH:line(c,4,5,20,5);line(c,9,3,15,3);pen.setStyle(Paint.Style.FILL);c.drawRect(6,8,18,21,pen);break;
            case STAR:for(int i=0;i<5;i++){line(c,12,2,15,8,21.51f,8.91f);c.rotate(72,12,12);}break;
            case QUEUE:line(c,3,6,16,6);line(c,3,11,13,11);line(c,3,16,10,16);pen.setStyle(Paint.Style.FILL);line(c,15,12,22,17,15,22);break;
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
