package cn.young.livetv;

final class PhoneSize {
    static int preview(int width,int height,float density){
        int reserved=Math.round(335*density);
        return Math.max(0,Math.min(width*9/16,Math.min(height/3,
                Math.max(height/5,height-reserved))));
    }
}
