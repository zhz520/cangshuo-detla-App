package cn.cangshuo.delta;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.imageio.stream.*;
import static cn.cangshuo.delta.Api.*;

// 只读专用上传请求，拒绝媒体 ID 或 URL。转成不含原始文件、元数据和透明隐藏层的公示图。
final class LicenseImage {
    static byte[] render(byte[] input,String mime,long club) {
        try(var stream=new MemoryCacheImageInputStream(new ByteArrayInputStream(input))) {
            var readers=ImageIO.getImageReaders(stream);
            require(readers.hasNext(),40000);
            var reader=readers.next();
            try {
                String format=reader.getFormatName().toLowerCase(Locale.ROOT);
                require((format.equals("png") || format.equals("jpeg")) && mime.equals("image/"+format),40000);
                reader.setInput(stream,true,true);
                int width=reader.getWidth(0),height=reader.getHeight(0);
                require(width>=240 && height>=240 && width<=2400 && height<=2400 && (long)width*height<=3_500_000,40000);
                var source=reader.read(0);
                double scale=Math.min(1.0,1600.0/Math.max(width,height));
                int w=(int)(width*scale),h=(int)(height*scale);
                var copy=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
                Graphics2D g=copy.createGraphics();
                try {
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    g.drawImage(source,0,0,w,h,Color.WHITE,null);
                    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    int size=Math.max(12,Math.min(w,h)/27);
                    g.setFont(new Font(Font.SANS_SERIF,Font.BOLD,size));
                    g.rotate(-Math.PI/7,w/2.0,h/2.0);
                    String label="CLUB "+club+" / DISPLAY ONLY";
                    int step=g.getFontMetrics().stringWidth(label)+size;
                    for(int y=-w;y<h+w;y+=size*3) for(int x=-h;x<w+h;x+=step) {
                        g.setColor(new Color(255,255,255,120));
                        g.drawString(label,x+1,y+1);
                        g.setColor(new Color(19,39,65,90));
                        g.drawString(label,x,y);
                    }
                } finally {g.dispose();}
                var out=new ByteArrayOutputStream();
                try(var encoded=new MemoryCacheImageOutputStream(out)) {
                    require(ImageIO.write(copy,"jpeg",encoded),50300);
                }
                require(out.size()>0 && out.size()<=1_572_864,41300);
                return out.toByteArray();
            } finally {reader.dispose();}
        } catch(IOException | IllegalArgumentException ex) {throw fail(40000);}
    }
}
