package dev.car.bridge;

import java.util.*;
import static dev.car.bridge.Checks.check;

final class DirectChecks {
    static void run() {
        List<String> seen=new ArrayList<>();
        BoxFrames f=new BoxFrames((key,data)->seen.add(key+":"+BoxFrames.hex(data)));
        // Synthetic AA55 payload containing another sync byte, then a 2E reference vector.
        byte[] a={(byte)0xaa,0x55,2,0x12,0x2e,0,0x41};
        byte[] b={0x2e,0x21,8,(byte)0xcc,15,0x45,0x44,1,0,0,0,0x71};
        f.feed(new byte[]{7,11,(byte)0xaa},3);
        for(byte x:a)f.feed(new byte[]{x},1);
        check(seen.equals(Arrays.asList("AA55.12:2E00")));
        f.feed(b,3);
        check(seen.size()==1);
        f.feed(Arrays.copyOfRange(b,3,b.length),b.length-3);
        check(seen.get(1).equals("2E.21:CC0F454401000000"));
        byte[] bad=b.clone();bad[4]^=1;
        f.feed(bad,bad.length);f.feed(a,a.length);
        check(seen.size()==3&&f.rejected>0);
        f.feed(new byte[]{(byte)0xaa,0x55,(byte)0xff},3);
        f.feed(b,b.length);f.gap();
        check(seen.size()==4&&f.valid==4);
        check(f.total==3+2*a.length+3*b.length+3);
        byte[] pair=new byte[2*b.length];
        System.arraycopy(b,0,pair,0,b.length);System.arraycopy(b,0,pair,b.length,b.length);
        f.feed(pair,pair.length);check(seen.size()==6);
        byte[] large=new byte[260];large[0]=(byte)0xaa;large[1]=0x55;large[2]=(byte)255;large[259]=(byte)254;
        f.feed(large,260);check(seen.size()==7&&seen.get(6).length()==518);
        // Captured byte layout from the project's earlier diagnostic screen. Changes are simulated.
        SignalTrial t=new SignalTrial();
        check(!t.mark(0));
        byte[] door={0};
        t.observe("0505",door,10);door[0]=1;
        t.observe("0506",new byte[]{1,2},10);
        t.observe("old",new byte[]{0},10);
        check(t.mark(15)&&t.stage()==1);
        check(!t.mark(16));
        t.observe("0505",new byte[]{0x21},20);
        t.observe("0506",new byte[]{1},20);
        check(t.mark(21));
        t.observe("0505",new byte[]{1},30);
        t.observe("0506",new byte[]{1,2},30);
        check(t.mark(31)&&t.stage()==3);
        check(t.result.contains("0505")&&t.result.contains("0x20")&&!t.result.contains("0506")&&!t.result.contains("old"));
        t.reset();check(t.stage()==0&&t.result.isEmpty());
        t.observe("late",new byte[]{1},100);
        check(!t.mark(10101));
        t.observe("s",new byte[]{1},11000);check(t.mark(11001));
        t.observe("s",new byte[]{1},11002);check(t.mark(11003));
        t.observe("s",new byte[]{1},11004);check(t.mark(11005)&&t.result.startsWith("No matching"));
        check(Unified.key("box","AA55.12")==null);
    }
}
