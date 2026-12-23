package dev.car.bridge;

import java.util.Arrays;

/** Passive serial frame candidates. Never assigns vehicle meanings or transmits replies.
 * References and profile limitations are in DIRECT.md. */
final class BoxFrames {
    interface Sink {void frame(String key,byte[] payload);}
    private final Sink sink;
    private final byte[] buffer=new byte[260]; // unsigned length + longest envelope
    private int n;
    long total,valid,rejected;
    BoxFrames(Sink sink){this.sink=sink;}
    static String hex(byte[] bytes){
        final String digits="0123456789ABCDEF";
        StringBuilder s=new StringBuilder(2*bytes.length);
        for(byte b:bytes)s.append(digits.charAt((b>>4)&15)).append(digits.charAt(b&15));
        return s.toString();
    }
    void feed(byte[] b,int count){
        for(int i=0;i<count;i++){
            buffer[n++]=b[i];total++;
            parse(false);
        }
    }
    // At an idle gap discard incomplete candidates, retaining any later complete frames.
    void gap(){parse(true);}
    private void skip(int bytes){
        n-=bytes;
        if(n>0)System.arraycopy(buffer,bytes,buffer,0,n);
    }
    private void parse(boolean flush){
        while(n>0){
            boolean aa=(buffer[0]&255)==0xaa;
            if(!aa&&buffer[0]!=0x2e||aa&&n>=2&&buffer[1]!=0x55){skip(1);continue;}
            int offset=aa?4:3;
            int size=n<3?260:(buffer[2]&255)+offset+1;
            if(n<size){
                if(!flush)return;
                skip(1);continue;
            }
            int sum=0;
            for(int i=aa?0:1;i<size-1;i++)sum+=buffer[i]&255;
            if((byte)(aa?sum:~sum)!=buffer[size-1]){rejected++;skip(1);continue;}
            String key=(aa?"AA55.":"2E.")+hex(new byte[]{buffer[aa?3:1]});
            byte[] payload=Arrays.copyOfRange(buffer,offset,size-1);
            skip(size);valid++;
            sink.frame(key,payload);
        }
    }
}
