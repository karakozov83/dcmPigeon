/*
 * @author Алексей Каракозов
 * 
 * 
 */
package DcmPigeon;

import java.io.IOException;
import java.net.ServerSocket;

/**
 *
 * @author Алексей
 */
public class MySocket {
    private static MySocket instance;
    
    public static synchronized MySocket getInstance(){
        if (instance == null) {instance = new MySocket();}
        return instance;
    }
    public void SocketStart(int port){
        Runnable socket = () -> {
            try {
                ServerSocket server = new ServerSocket(port);
            }catch(IOException ex){
                System.exit(1);
            }
        };
        socket.run();
    }
}
