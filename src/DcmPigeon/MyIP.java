/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package DcmPigeon;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Enumeration;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Утилита для получения сетевой информации
 * @author User
 */
public class MyIP {

    /**
     * Возвращает IP адрес для перенаправления портов
     * @return IP адрес или сообщение об ошибке
     */
    public String getYourIp() {
        try {
            String defaultGateway = getDefaultGateway();
            if (defaultGateway == null || defaultGateway.isEmpty()) {
                return getLocalIpAddress();
            }
            
            // Берем первые 2 октета шлюза для поиска совпадения
            String gatewayPrefix = getNetworkPrefix(defaultGateway);
            
            TreeSet<String> ipAddresses = getIpAddressList();
            for (String ip : ipAddresses) {
                if (ip.startsWith(gatewayPrefix) && !ip.equals(defaultGateway)) {
                    return ip;
                }
            }
            
            // Если не нашли подходящий IP, возвращаем первый не-loopback
            return getLocalIpAddress();
            
        } catch (Exception e) {
            return "Ошибка определения IP: " + e.getMessage();
        }
    }

    /**
     * Получает список всех IP адресов интерфейсов
     */
    private TreeSet<String> getIpAddressList() {
        TreeSet<String> ipAddresses = new TreeSet<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface iface = interfaces.nextElement();
                if (iface.isLoopback() || !iface.isUp()) continue;

                Enumeration<InetAddress> addresses = iface.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress addr = addresses.nextElement();
                    if (addr.getHostAddress().contains(":")) continue; // Пропускаем IPv6
                    ipAddresses.add(addr.getHostAddress());
                }
            }
        } catch (SocketException e) {
            System.err.println("Ошибка получения списка сетевых интерфейсов: " + e.getMessage());
        }
        return ipAddresses;
    }

    /**
     * Получает адрес шлюза по умолчанию
     */
    private String getDefaultGateway() {
        try {
            String os = System.getProperty("os.name").toLowerCase();
            
            if (os.contains("win")) {
                return getWindowsGateway();
            } else if (os.contains("nix") || os.contains("nux") || os.contains("mac")) {
                return getUnixGateway();
            }
            
        } catch (IOException e) {
            System.err.println("Ошибка получения шлюза: " + e.getMessage());
        }
        return null;
    }

    /**
     * Получает шлюз для Windows систем
     */
    private String getWindowsGateway() throws IOException {
        Process process = Runtime.getRuntime().exec("ipconfig");
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), System.getProperty("os.name").toLowerCase().contains("рус") ? "CP866" : "UTF-8"))) {
            
            String line;
            Pattern gatewayPattern = Pattern.compile(".*(Шлюз|Gateway).*?:\\s*([0-9]{1,3}\\.[0-9]{1,3}\\.[0-9]{1,3}\\.[0-9]{1,3})");
            
            while ((line = reader.readLine()) != null) {
                Matcher matcher = gatewayPattern.matcher(line);
                if (matcher.find()) {
                    return matcher.group(2);
                }
            }
        }
        return null;
    }

    /**
     * Получает шлюз для Unix систем (Linux/Mac)
     */
    private String getUnixGateway() throws IOException {
        // Попробуем несколько команд для надежности
        String[] commands = {"ip route | grep default", "netstat -rn | grep '^0.0.0.0'", "route -n | grep '^0.0.0.0'"};
        
        for (String command : commands) {
            try {
                Process process = Runtime.getRuntime().exec(new String[]{"sh", "-c", command});
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                    String line = reader.readLine();
                    if (line != null) {
                        String[] parts = line.trim().split("\\s+");
                        for (String part : parts) {
                            if (part.matches("([0-9]{1,3}\\.){3}[0-9]{1,3}")) {
                                return part;
                            }
                        }
                    }
                }
            } catch (IOException e) {
                // Пробуем следующую команду

            }
        }
        return null;
    }

    /**
     * Получает префикс сети из IP адреса
     */
    private String getNetworkPrefix(String ipAddress) {
        String[] parts = ipAddress.split("\\.");
        if (parts.length >= 2) {
            return parts[0] + "." + parts[1] + ".";
        }
        return ipAddress;
    }

    /**
     * Получает локальный IP адрес (не loopback)
     * @return 
     */
    public String getLocalIpAddress() {
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface iface = interfaces.nextElement();
                if (iface.isLoopback() || !iface.isUp()) continue;

                Enumeration<InetAddress> addresses = iface.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress addr = addresses.nextElement();
                    String ip = addr.getHostAddress();
                    if (!ip.contains(":") && !ip.equals("127.0.0.1")) {
                        return ip;
                    }
                }
            }
        } catch (SocketException e) {
            System.err.println("Ошибка получения локального IP: " + e.getMessage());
        }
        return "127.0.0.1";
    }

    /**
     * Получает IP адрес по умолчанию (основной метод)
     * @return 
     */
    public String getDefaultIp() {
        String ip = getYourIp();
        if (ip.startsWith("Ошибка") || ip.equals("127.0.0.1")) {
            return getLocalIpAddress();
        }
        return ip;
    }

    /**
     * Тестовый метод для проверки работы
     * @param args
     */
    public static void main(String[] args) {
        MyIP ipUtil = new MyIP();
        System.out.println("Ваш IP: " + ipUtil.getYourIp());
        System.out.println("Локальный IP: " + ipUtil.getLocalIpAddress());
        System.out.println("IP по умолчанию: " + ipUtil.getDefaultIp());
        System.out.println("Шлюз: " + ipUtil.getDefaultGateway());
    }
}
