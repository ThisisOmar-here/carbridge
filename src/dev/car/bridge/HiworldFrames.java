package dev.car.bridge;

import java.util.*;

/** Pure parsing for the Hiworld lines Car Info writes to its log ("rev: 5AA5…"). No Android, desktop tested.
 *  Frame: 5A A5 LL CC data…. Meanings beyond the raw command byte are candidates seen on other cars. */
final class HiworldFrames {
    private HiworldFrames(){}
    static final int MAX=300;
    /** Malformed candidates seen (cut, odd length, junk glued on, too long). Kept as a count for diagnostics. */
    static final java.util.concurrent.atomic.AtomicLong malformed=new java.util.concurrent.atomic.AtomicLong();
    /** A whole hex token at the start of s: an even number of digits, then the end or whitespace.
     *  Null if shorter than 4 bytes, longer than MAX, or malformed. */
    static byte[] hex(String s){
        if(s==null)return null;
        int len=0;
        while(len<s.length()&&Character.digit(s.charAt(len),16)>=0)len++;
        boolean whole=len==s.length()||Character.isWhitespace(s.charAt(len));
        if(len<8)return null;
        if(!whole||len%2!=0||len>2*MAX){malformed.incrementAndGet();return null;}
        byte[] b=new byte[len/2];
        for(int i=0;i<b.length;i++)b[i]=(byte)((Character.digit(s.charAt(2*i),16)<<4)|Character.digit(s.charAt(2*i+1),16));
        return b;
    }
    /** The frame inside one log line, or null. */
    static byte[] fromLine(String line){
        if(line==null)return null;
        // The header must start a token: "F5AA5…" is a malformed token, not a frame inside it.
        String up=line.toUpperCase(java.util.Locale.US);
        for(int at=up.indexOf("5AA5");at>=0;at=up.indexOf("5AA5",at+1)){
            if(at>0&&Character.digit(up.charAt(at-1),16)>=0){malformed.incrementAndGet();continue;}
            return hex(line.substring(at));
        }
        return null;
    }
    static boolean framed(byte[] b){return b!=null&&b.length>=4&&(b[0]&255)==0x5a&&(b[1]&255)==0xa5;}
    static int command(byte[] b){return framed(b)?b[3]&255:-1;}
    /** Hiworld layout 5A A5 LL CC data[LL] checksum: the whole frame is LL+5 bytes ("5AA50A12…AA" from Car Info is 15). */
    static boolean complete(byte[] b){return framed(b)&&b.length==(b[2]&255)+5;}
    /** Readings for one frame: key → value text. Always includes the raw frame. */
    static Map<String,String> decode(byte[] b){
        Map<String,String> out=new LinkedHashMap<>();
        if(b==null||b.length==0)return out;
        String hex=BoxFrames.hex(b);
        if(!framed(b)){out.put("bytes",hex);return out;}
        int cmd=command(b);
        // A length that disagrees with the frame is kept apart, never read as a car value.
        if(!complete(b)){out.put("frame.bad_length",hex);return out;}
        out.put(String.format(Locale.US,"frame.0x%02x",cmd),hex);
        if(cmd==0x12&&b.length>6){
            String bits=Integer.toBinaryString(b[6]&255);
            out.put("door_bits.candidate","00000000".substring(bits.length())+bits);
        }
        return out;
    }
}
