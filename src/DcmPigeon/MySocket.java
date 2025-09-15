/*
 * @author Алексей Каракозов
 * 
 * 
 */
package DcmPigeon;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 *
 * @author Алексей
 */
public class MySocket {
    private static final Logger LOGGER = Logger.getLogger(MySocket.class.getName());
    private static MySocket instance;
    private final ExecutorService executorService;
    private ServerSocket serverSocket;
    
    private MySocket() {
        this.executorService = Executors.newCachedThreadPool();
    }
    
    public static synchronized MySocket getInstance() {
        if (instance == null) {
            instance = new MySocket();
        }
        return instance;
    }
    
    /**
     * Запускает серверный сокет на указанном порту
     * @param port порт для прослушивания
     * @return true если сокет успешно запущен, false в случае ошибки
     */
    public boolean startSocket(int port) {
        return startSocket(port, 50); // backlog по умолчанию
    }
    
    /**
     * Запускает серверный сокет на указанном порту с заданным backlog
     * @param port порт для прослушивания
     * @param backlog максимальная длина очереди входящих соединений
     * @return true если сокет успешно запущен, false в случае ошибки
     */
    public boolean startSocket(int port, int backlog) {
        try {
            if (serverSocket != null && !serverSocket.isClosed()) {
                stopSocket(); // Закрываем предыдущий сокет если он был открыт
            }
            
            serverSocket = new ServerSocket(port, backlog);
            LOGGER.log(Level.INFO, "Серверный сокет запущен на порту: {0}", port);
            
            // Запускаем в отдельном потоке для неблокирующей работы
            executorService.submit(() -> {
                try {
                    listenForConnections();
                } catch (IOException e) {
                    LOGGER.log(Level.SEVERE, "Ошибка в основном цикле сокета", e);
                }
            });
            
            return true;
            
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, "Ошибка запуска серверного сокета на порту: " + port, ex);
            return false;
        }
    }
    
    /**
     * Основной цикл прослушивания входящих соединений
     */
    private void listenForConnections() throws IOException {
        while (serverSocket != null && !serverSocket.isClosed()) {
            try {
                // Здесь можно добавить обработку входящих соединений
                // Socket clientSocket = serverSocket.accept();
                // handleClientConnection(clientSocket);
                
                // Временная заглушка - просто слушаем порт
                Thread.sleep(1000); // Не грузим CPU
                
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                LOGGER.log(Level.WARNING, "Поток сокета прерван", e);
                break;
            }
        }
    }
    
    /**
     * Останавливает серверный сокет
     */
    public void stopSocket() {
        if (serverSocket != null && !serverSocket.isClosed()) {
            try {
                serverSocket.close();
                LOGGER.info("Серверный сокет остановлен");
            } catch (IOException e) {
                LOGGER.log(Level.WARNING, "Ошибка при закрытии сокета", e);
            }
        }
    }
    
    /**
     * Проверяет запущен ли сокет
     * @return true если сокет активен
     */
    public boolean isSocketRunning() {
        return serverSocket != null && !serverSocket.isClosed();
    }
    
    /**
     * Возвращает порт на котором работает сокет
     * @return номер порта или -1 если сокет не запущен
     */
    public int getSocketPort() {
        if (serverSocket != null && !serverSocket.isClosed()) {
            return serverSocket.getLocalPort();
        }
        return -1;
    }
    
    /**
     * Освобождает ресурсы и останавливает все потоки (реализация AutoCloseable)
     */
    public void close() {
        shutdown();
    }
    
    /**
     * Освобождает ресурсы и останавливает все потоки
     */
    public void shutdown() {
        // Закрываем ServerSocket
        if (serverSocket != null && !serverSocket.isClosed()) {
            try {
                serverSocket.close();
                LOGGER.info("Серверный сокет остановлен");
            } catch (IOException e) {
                LOGGER.log(Level.WARNING, "Ошибка при закрытии сокета", e);
            }
        }
        
        // Закрываем ExecutorService
        if (executorService != null && !executorService.isShutdown()) {
            executorService.shutdown();
            LOGGER.info("ExecutorService остановлен");
        }
        
        LOGGER.info("MySocket полностью остановлен");
    }
    
    /**
     * Проверяет доступность порта
     * @param port порт для проверки
     * @return true если порт свободен
     */
    public static boolean isPortAvailable(int port) {
        try (ServerSocket testSocket = new ServerSocket(port)) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }
    
    
}
