package es.ribera.live;
import android.content.Context;
import android.net.*;
import es.ribera.live.core.RtspClient;
import java.io.IOException;
import java.net.*;
import java.util.concurrent.*;
import javax.net.ssl.*;

final class NetworkRouter implements AutoCloseable {
    private final ConnectivityManager cm;private ConnectivityManager.NetworkCallback cellularCallback;private volatile Network cellular;private final CountDownLatch available=new CountDownLatch(1);private volatile boolean closed;
    NetworkRouter(Context c){cm=(ConnectivityManager)c.getSystemService(Context.CONNECTIVITY_SERVICE);}
    Network cameraNetwork()throws IOException {
        for(Network n:cm.getAllNetworks()){NetworkCapabilities cap=cm.getNetworkCapabilities(n);LinkProperties lp=cm.getLinkProperties(n);if(cap==null||lp==null||!cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))continue;
            for(LinkAddress a:lp.getLinkAddresses()){byte[] raw=a.getAddress().getAddress();if(raw.length==4&&(raw[0]&255)==192&&(raw[1]&255)==168&&(raw[2]&255)==1)return n;}}
        throw new IOException("Conecta el Wi-Fi de la GA200 (192.168.1.x) desde Ajustes, sin abrir iSmart DV2.");
    }
    synchronized void requestCellular()throws IOException {if(closed)throw new IOException("Conexión cancelada");NetworkRequest req=new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build();cellularCallback=new ConnectivityManager.NetworkCallback(){@Override public void onAvailable(Network n){cellular=n;available.countDown();}@Override public void onLost(Network n){if(n.equals(cellular))cellular=null;}@Override public void onUnavailable(){available.countDown();}};try{cm.requestNetwork(req,cellularCallback,15000);}catch(RuntimeException e){throw new IOException("No se puede solicitar la red móvil. Activa los datos.",e);}}
    Network awaitCellular()throws IOException {try{available.await(17,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("Conexión cancelada");}Network n=cellular;if(n==null||closed)throw new IOException("Red móvil no disponible. Activa datos 4G/5G y vuelve a intentar.");return n;}
    RtspClient.NetworkIo cameraIo(Network n){return new RtspClient.NetworkIo(){public Socket tcp(String host,int port)throws IOException{Socket s=n.getSocketFactory().createSocket();try{s.connect(new InetSocketAddress(host,port),5000);return s;}catch(IOException e){s.close();throw e;}}public DatagramSocket udp(InetAddress addr,int port)throws IOException{DatagramSocket s=new DatagramSocket(null);try{n.bindSocket(s);s.bind(new InetSocketAddress(addr,port));s.setReceiveBufferSize(512*1024);return s;}catch(IOException e){s.close();throw e;}}};}
    Socket internetSocket(String host,int port,boolean tls)throws IOException {Network n=awaitCellular();IOException last=null;for(InetAddress address:n.getAllByName(host)){Socket raw=n.getSocketFactory().createSocket();try{raw.connect(new InetSocketAddress(address,port),7000);raw.setTcpNoDelay(true);raw.setSoTimeout(10000);if(!tls)throw new IOException("La emisión pública requiere RTMPS");SSLSocket ssl=(SSLSocket)((SSLSocketFactory)SSLSocketFactory.getDefault()).createSocket(raw,host,port,true);SSLParameters params=ssl.getSSLParameters();params.setEndpointIdentificationAlgorithm("HTTPS");ssl.setSSLParameters(params);ssl.startHandshake();return ssl;}catch(IOException e){last=e;try{raw.close();}catch(IOException ignored){}}}throw new IOException("No se puede conectar al servidor RTMPS por datos móviles",last);}
    @Override public synchronized void close(){closed=true;available.countDown();if(cellularCallback!=null){try{cm.unregisterNetworkCallback(cellularCallback);}catch(RuntimeException ignored){}cellularCallback=null;}}
}
