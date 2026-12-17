package es.ribera.live;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import android.view.Surface;
import es.ribera.live.core.*;
import java.io.IOException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class LiveService extends Service {
    static final String START="es.ribera.live.START", STOP="es.ribera.live.STOP";
    static volatile boolean running=false, usingLogos=true, broadcasting=false, previewReady=false, stoppingSession=false;
    static volatile String status="Preparado", detail="Conecta el Wi-Fi de la GA200", resolution="—";
    static volatile long frames=0, lost=0, sent=0;
    private static final String CHANNEL="live";
    private Session session;
    private volatile Surface surface;
    private final Handler main=new Handler(Looper.getMainLooper());
    final class LocalBinder extends Binder { LiveService service(){return LiveService.this;} }
    private final LocalBinder binder=new LocalBinder();
    @Override public IBinder onBind(Intent intent){return binder;}
    void setSurface(Surface s){surface=s;Session x=session;if(x!=null){x.preview.surface(s);OverlayEncoder o=x.overlay;if(o!=null)o.surface(s);}}
    @Override public void onCreate(){super.onCreate();NotificationManager nm=getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Emisión de vídeo",NotificationManager.IMPORTANCE_LOW));}
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(i==null)return START_NOT_STICKY;
        if(STOP.equals(i.getAction())){if(session!=null)session.cancel();else stopSelf();return START_NOT_STICKY;}
        if(!START.equals(i.getAction()))return START_NOT_STICKY;
        boolean broadcast=i.getBooleanExtra("broadcast",false), mic=broadcast&&i.getBooleanExtra("mic",false);
        if(session!=null){
            // A preview can become a broadcast without opening a second RTSP session.
            if(broadcast&&previewReady&&!broadcasting&&!stoppingSession){
                String endpoint=i.getStringExtra("endpoint"),key=i.getStringExtra("key");
                if(endpoint==null||!endpoint.startsWith("rtmps://")||key==null||key.trim().isEmpty()){
                    update("Cámara conectada","Introduce un servidor RTMPS y una clave válidos.");return START_NOT_STICKY;
                }
                try{foreground(mic);session.promote(endpoint,key,mic);}
                catch(Exception e){update("Cámara conectada","No se pudo iniciar la emisión. Revisa los permisos del micrófono.");}
            }
            return START_NOT_STICKY;
        }
        usingLogos=i.getBooleanExtra("logos",true);broadcasting=broadcast;previewReady=false;stoppingSession=false;
        frames=lost=sent=0;resolution="—";status="Conectando";detail="Preparando la conexión";running=true;
        try{
            foreground(mic);
            Session x=new Session(broadcast,i.getBooleanExtra("tcp",false),mic,usingLogos,i.getStringExtra("endpoint"),i.getStringExtra("key"));
            session=x;x.preview.surface(surface);new Thread(x,"RTSP GA200").start();
        }catch(Exception e){running=false;broadcasting=false;previewReady=false;stoppingSession=false;status="Error";detail="Android no permitió iniciar el servicio. Revisa los permisos.";stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();}
        return START_NOT_STICKY;
    }
    private void foreground(boolean mic){
        int types=ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE|(mic?ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE:0);
        if(Build.VERSION.SDK_INT>=29)startForeground(1,notification(),types);else startForeground(1,notification());
    }
    private Notification notification(){
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,LiveService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_ribera).setContentTitle("Ribera Live · "+status).setContentText(detail).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).addAction(new Notification.Action.Builder(null,"Detener",stop).build()).build();
    }
    private void update(String s,String d){status=s;detail=d;main.post(()->{if(running)getSystemService(NotificationManager.class).notify(1,notification());});}
    @Override public void onDestroy(){if(session!=null)session.cancel();super.onDestroy();}
    private static final class Packet{
        final RtpH264.Frame video;final byte[] audio;final long time;final boolean config;
        Packet(RtpH264.Frame v,long t){video=v;audio=null;time=t;config=false;}
        Packet(byte[] a,long t,boolean c){video=null;audio=a;time=t;config=c;}
    }
    private final class Session implements Runnable,RtspClient.Callback{
        final boolean tcp,logos;volatile boolean broadcast,mic,cellularReady;volatile String endpoint,key;final AtomicBoolean stopping=new AtomicBoolean();
        final Preview preview=new Preview();final ArrayBlockingQueue<Packet> queue=new ArrayBlockingQueue<>(180);
        volatile RtspClient rtsp;volatile RtmpPublisher publisher;volatile AudioEncoder audio;volatile NetworkRouter router;volatile String error;
        volatile OverlayEncoder overlay;Thread writer,audioThread,overlayThread;volatile Thread promotionThread;RtspClient.Config config;volatile byte[] outputSps,outputPps;int[] size;volatile long basePts=Long.MIN_VALUE;long baseWall,previousPts=Long.MIN_VALUE;
        Session(boolean b,boolean t,boolean m,boolean l,String e,String k){broadcast=b;tcp=t;mic=m;logos=l;endpoint=e;key=k;}
        void fail(String why){if(stopping.compareAndSet(false,true)){stoppingSession=true;error=why;update("Deteniendo",why);OverlayEncoder o=overlay;if(o!=null)o.stop();RtspClient r=rtsp;if(r!=null)r.requestStop();RtmpPublisher p=publisher;if(p!=null)p.close();}}
        void cancel(){if(stopping.compareAndSet(false,true)){stoppingSession=true;update("Deteniendo","Cerrando la sesión de cámara");OverlayEncoder o=overlay;if(o!=null)o.stop();RtspClient r=rtsp;if(r!=null)r.requestStop();RtmpPublisher p=publisher;if(p!=null)p.close();NetworkRouter n=router;if(n!=null)n.close();}}
        void promote(String e,String k,boolean m){
            if(stopping.get()||broadcast||!previewReady)return;
            endpoint=e;key=k;mic=m;broadcast=true;broadcasting=true;previewReady=false;
            update("Conectando a YouTube","Conservando la conexión de cámara · solicitando datos móviles");
            promotionThread=new Thread(()->{
                try{
                    if(stopping.get())return;
                    router.requestCellular();router.awaitCellular();
                    if(stopping.get())return;
                    update("Conectando a YouTube","Datos móviles disponibles · esperando fotograma clave");
                    cellularReady=true;
                    main.postDelayed(()->{if(session==this&&!stopping.get()&&broadcast&&basePts==Long.MIN_VALUE)fail("No llegó un fotograma clave para iniciar la emisión. Detén y vuelve a probar.");},15000);
                }catch(Exception ex){if(!stopping.get())fail("No se pudo abrir la red móvil. Comprueba los datos 4G/5G.");}
            },"Preparar emisión");promotionThread.start();
        }
        void previewFrameReady(){
            if(!broadcast&&!previewReady&&!stopping.get()){
                previewReady=true;
                update("Cámara conectada",logos?"Previsualización con los dos logos · preparada para emitir":"Previsualización local · preparada para emitir");
            }
        }
        @Override public void run(){
            PowerManager.WakeLock wake=null;
            try{
                if(broadcast&&(endpoint==null||!endpoint.startsWith("rtmps://")||key==null||key.trim().isEmpty()))throw new IOException("Introduce el servidor RTMPS y la clave de emisión.");
                PowerManager pm=getSystemService(PowerManager.class);wake=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"RiberaLive:session");wake.acquire();
                router=new NetworkRouter(LiveService.this);
                if(broadcast){update("Conectando","Solicitando datos móviles");router.requestCellular();router.awaitCellular();cellularReady=true;}
                if(stopping.get())return;
                android.net.Network wifi=router.cameraNetwork();
                update("Conectando","Abriendo RTSP por "+(tcp?"TCP":"UDP"));
                rtsp=new RtspClient(router.cameraIo(wifi),RtspClient.CAMERA_URL,tcp,this);
                if(!stopping.get())rtsp.run();
            }catch(Exception e){if(!stopping.get())fail(e instanceof IOException&&e.getMessage()!=null?e.getMessage():"No se pudo completar la sesión.");}
            finally{
                stopping.set(true);stoppingSession=true;if(audio!=null)audio.stop();if(publisher!=null)publisher.close();if(router!=null)router.close();if(rtsp!=null)rtsp.close();preview.close();if(overlay!=null)overlay.stop();if(overlayThread!=null){try{overlayThread.join(2000);}catch(InterruptedException ignored){Thread.currentThread().interrupt();}}
                if(promotionThread!=null)promotionThread.interrupt();if(writer!=null)writer.interrupt();if(audioThread!=null)audioThread.interrupt();if(wake!=null&&wake.isHeld())wake.release();
                main.post(()->{if(session==this){session=null;running=false;broadcasting=false;previewReady=false;stoppingSession=false;status=error==null?"Detenido":"Error";detail=error==null?"Sesión cerrada":error;stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();}});
            }
        }
        @Override public void configured(RtspClient.Config c)throws IOException{
            config=c;try{size=H264Sps.dimensions(c.sps);}catch(RuntimeException e){throw new IOException("No se pudo interpretar la resolución H.264");}
            resolution=size[0]+" × "+size[1];
            if(logos){
                update("Preparando logos","Configurando decodificador y codificador H.264 del móvil");
                overlay=new OverlayEncoder(LiveService.this,c,size,new OverlayEncoder.Output(){
                    public void config(byte[] s,byte[] p){outputSps=s;outputPps=p;}
                    public void frame(RtpH264.Frame f){if(stopping.get())return;if(broadcast){if(cellularReady)transmit(f);}else previewFrameReady();}
                    public void failure(String reason){fail(reason);}
                });overlay.surface(surface);overlayThread=new Thread(overlay,"Composición de logos");overlayThread.start();
            }else{outputSps=c.sps;outputPps=c.pps;preview.configure(c,size);update("Esperando imagen","H.264 recibido; esperando el primer fotograma clave");}
        }
        @Override public void frame(RtpH264.Frame f){
            if(stopping.get())return;frames++;if(rtsp!=null)lost=rtsp.lost();
            if(logos){OverlayEncoder o=overlay;if(o!=null&&!o.submit(f)&&!stopping.get())fail("El móvil no mantiene el ritmo de la composición con logos. Prueba el modo directo.");return;}
            preview.frame(f);
            if(broadcast){if(cellularReady)transmit(f);}else previewFrameReady();
        }
        void transmit(RtpH264.Frame f){
            if(stopping.get())return;
            if(basePts==Long.MIN_VALUE){
                if(!f.key||outputSps==null||outputPps==null)return;
                basePts=f.pts90k;baseWall=System.nanoTime();previousPts=f.pts90k;
                update("Conectando a YouTube",logos?"Abriendo la sesión RTMPS con logos":"Abriendo la sesión RTMPS directa");
                offer(new Packet(f,0));writer=new Thread(this::publish,"RTMPS emisión");writer.start();
            }else{
                if(f.pts90k<previousPts){fail("El vídeo presenta fotogramas reordenados, incompatibles con la temporización de esta versión.");return;}
                previousPts=f.pts90k;offer(new Packet(f,(f.pts90k-basePts)/90));
            }
        }
        void offer(Packet p){if(!stopping.get()&&!queue.offer(p))fail("La salida no mantiene el ritmo de la cámara. Revisa la cobertura móvil.");}
        void publish(){
            try{
                if(stopping.get())return;
                RtmpPublisher p=new RtmpPublisher(router::internetSocket,this::fail);publisher=p;
                if(stopping.get()){p.close();return;}
                p.connect(endpoint.trim(),key.trim(),size[0],size[1],outputSps,outputPps);
                if(stopping.get())return;
                update("Emitiendo",logos?"Señal con logos aceptada · verifica YouTube Studio":"Señal directa aceptada · verifica YouTube Studio");
                audio=new AudioEncoder(mic,Math.max(0,(System.nanoTime()-baseWall)/1_000_000L),new AudioEncoder.Output(){
                    public void config(byte[] b){offer(new Packet(b,0,true));}
                    public void frame(byte[] b,long ms){offer(new Packet(b,ms,false));}
                    public void failure(String reason){fail(reason);}
                });audioThread=new Thread(audio,"Audio AAC");audioThread.start();
                while(!stopping.get()){Packet data=queue.poll(500,TimeUnit.MILLISECONDS);if(data==null)continue;if(data.video!=null){p.video(data.video,data.time);sent++;}else if(data.config){p.audioConfig(data.audio);}else p.audio(data.audio,data.time);}
            }catch(Exception e){if(!stopping.get())fail("No se pudo mantener la emisión RTMPS. Verifica clave, cobertura y activación del directo.");}
            finally{if(audio!=null)audio.stop();if(publisher!=null)publisher.close();}
        }
    }
}
