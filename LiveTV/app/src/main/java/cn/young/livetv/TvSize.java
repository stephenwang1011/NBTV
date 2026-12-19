package cn.young.livetv;

final class TvSize {
    final float unit;
    final int panel, safeX, safeY;
    TvSize(int width, int height){
        unit=height/540f;
        panel=Math.min(px(540), Math.round(width*0.64f));
        safeX=Math.round(width*0.04f);
        safeY=Math.round(height*0.04f);
    }
    int px(int value){return Math.round(value*unit);}
}
