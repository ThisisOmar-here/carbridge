package dev.car.bridge;

import android.bluetooth.*;
import android.content.Context;
import android.net.*;
import java.net.*;
import java.util.*;
import java.io.*;
import java.util.concurrent.*;

final class ObdLink implements Elm.Sink {
    private final Context ctx;
    private final String device;
    private final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
    private final ExecutorService executor=Executors.newSingleThreadExecutor();
    private volatile boolean stopped;
    private volatile Closeable transport;
    ObdLink(Context c,String address){ctx=c;device=address;}
    public boolean active(){return !stopped;}
    public synchronized void status(String s){if(!stopped) Sensors.status("obd",s);}
    public synchronized void value(int id,byte[] b,boolean pending,String ecu){
        if(stopped)return;
        String raw=Obd.hex(b);
        for(Obd.Field f:Obd.catalog(id)){
            Object v=f.size==0?raw:f.decode(b);
            String state=pending?"pending":v==null?"unavailable":f.size==0?"raw":"ok";
            Sensors.put(new Sensors.Sample("obd",f.key,v,f.unit,"01"+Obd.hex(id),raw,state,ecu));
        }
    }
    public void identity(String vin){if(!stopped)Garage.observe(ctx,vin);}
    public synchronized void extra(String key,Object value,String unit,String pid,String state){
        if(!stopped) Sensors.put(new Sensors.Sample("obd",key,value,unit,pid,null,state));
    }
    static boolean local(String addr) {
        if(!addr.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}:[0-9]{1,5}"))return false;
        String[] parts=addr.split("[.:]");
        int port=Integer.parseInt(parts[4]);
        for(int i=0;i<4;i++) if(Integer.parseInt(parts[i])>255 || (parts[i].length()>1 && parts[i].startsWith("0")))return false;
        int second=Integer.parseInt(parts[1]);
        return port>0 && port<=65535 && (addr.startsWith("10.") || addr.startsWith("192.168.") ||
            (addr.startsWith("172.") && second>=16 && second<=31));
    }
    private synchronized void attach(Closeable connection) throws IOException {
        if(stopped){connection.close();throw new IOException("Stopped");}
        transport=connection;
    }
    private Elm.Port connect() throws Exception {
        if(local(device)) {
            Socket s=new Socket(); attach(s);
            ConnectivityManager cm=ctx.getSystemService(ConnectivityManager.class);
            for(Network network:cm.getAllNetworks()){
                NetworkCapabilities cap=cm.getNetworkCapabilities(network);
                if(cap!=null && cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)){
                    network.bindSocket(s); break;
                }
            }
            String[] a=device.split(":");
            s.connect(new InetSocketAddress(a[0],Integer.parseInt(a[1])),8000);
            s.setSoTimeout(20000);
            return new Elm.Port(s.getInputStream(),s.getOutputStream());
        }
        BluetoothManager manager=ctx.getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter=manager==null?null:manager.getAdapter();
        if(adapter==null || !BluetoothAdapter.checkBluetoothAddress(device))throw new IOException("Invalid Bluetooth adapter");
        BluetoothSocket s=adapter.getRemoteDevice(device).createRfcommSocketToServiceRecord(
            UUID.fromString("00001101-0000-1000-8000-00805f9b34fb"));
        attach(s); s.connect();
        return new Elm.Port(s.getInputStream(),s.getOutputStream());
    }
    private void disconnect(){
        Closeable s=transport;
        if(s!=null)try{s.close();}catch(IOException ignored){}
    }
    private <T> T timed(Callable<T> task,int seconds) throws Exception {
        ScheduledFuture<?> timeout=timer.schedule(this::disconnect,seconds,TimeUnit.SECONDS);
        try{return task.call();}finally{timeout.cancel(false);}
    }
    /** Seconds to wait before reconnect attempt n (1-based): 2, 4, 8, 16, then every 30. */
    static int backoff(int attempt){return Math.min(30,1<<Math.min(attempt,5));}
    void start(){
        Sensors.clear("obd","Connecting to adapter");
        executor.execute(()->{
            int attempt=0;
            try {
                while(!stopped){
                    long began=System.nanoTime();
                    try {
                        Elm.Port port=timed(this::connect,18);
                        Elm.run(cmd->timed(()->port.ask(cmd),cmd.equals("0100")||cmd.startsWith("ATTP")?25:10),this,
                            Elm.REAL,Garage.load(ctx).canFirst());
                        return;
                    } catch(SecurityException e) {
                        synchronized(this){if(!stopped) Sensors.clear("obd","Bluetooth access denied");}
                        return;
                    } catch(Exception e) {
                        disconnect();
                        if(stopped) return;
                        // A session that ran for a minute counts as healthy, so the delay starts short again.
                        if(System.nanoTime()-began>60_000_000_000L) attempt=0;
                        int wait=backoff(++attempt);
                        String why=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
                        synchronized(this){if(!stopped) Sensors.clear("obd","Reconnecting in "+wait+" s · "+why);}
                        for(int i=0;i<wait*10 && !stopped;i++) Thread.sleep(100);
                    }
                }
            } catch(InterruptedException stop) {
                Thread.currentThread().interrupt();
            } finally {disconnect(); timer.shutdownNow(); executor.shutdown();}
        });
    }
    synchronized void close(){
        stopped=true; disconnect(); timer.shutdownNow(); executor.shutdownNow();
        Sensors.clear("obd","Stopped");
    }
}
