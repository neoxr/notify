import javax.imageio.ImageIO;
import java.io.File;
import java.awt.image.BufferedImage;
import java.util.Arrays;

class CheckNavigation {
    static int luminance(int rgb) {
        return ((rgb>>16 & 255)*299+(rgb>>8 & 255)*587+(rgb & 255)*114)/1000;
    }
    public static void main(String[] args) throws Exception {
        boolean pass=true;
        int sdk = Integer.parseInt(java.nio.file.Files.readString(java.nio.file.Path.of("preview/sdk.txt")).trim());
        String[] themes = {"Light","Light-Blur","Dark","Dark-Blur","AMOLED","System"};
        for(String theme: args.length == 0 ? themes : args) {
            BufferedImage im=ImageIO.read(new File("preview/"+(args.length==0 ? "theme-" : "")+theme+".png"));
            int w=im.getWidth(), h=im.getHeight();
            int depth=Math.min(90,w/10);
            int[] bottom=new int[w*6];
            for(int i=0;i<bottom.length;i++)bottom[i]=luminance(im.getRGB(i%w,h-1-i/w));
            Arrays.sort(bottom);
            int bg=bottom[bottom.length/2];
            boolean light=bg>=150;
            // The emulator starts in day mode. home-dark is captured after switching OS mode.
            boolean expectLight = !theme.equals("home-dark") &&
                (sdk >= 35 || theme.equals("System") || theme.startsWith("Light"));
            boolean correct = light == expectLight;
            int count=0, maxContrast=0;
            System.out.printf("%s %dx%d background=%d%n",theme,w,h,bg);
            for(int y=h-depth;y<h;y+=6){
                StringBuilder row=new StringBuilder();
                for(int x=0;x<w;x+=10){
                    int n=0;
                    for(int i=x;i<Math.min(w,x+10);i++)for(int j=y;j<Math.min(y+6,h);j++){
                        int value=luminance(im.getRGB(i,j));
                        int contrast=light?bg-value:value-bg;
                        maxContrast=Math.max(maxContrast,contrast);
                        if(contrast>=80){n++;count++;}
                    }
                    row.append(n>15?'#':n>3?'+':n>0?'.':' ');
                }
                System.out.println("|"+row+"|");
            }
            System.out.printf("NAVIGATION %s bg=%d contrast=%d visiblePixels=%d polarity=%s%n",theme,bg,maxContrast,count,correct);
            if(!correct || count<32)pass=false;
        }
        if(!pass)throw new AssertionError("Verify navigation area before publishing");
    }
}
