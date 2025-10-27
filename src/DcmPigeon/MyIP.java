/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package DcmPigeon;

/**
 *
 * @author User
 */
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Enumeration;
import java.util.StringTokenizer;
import java.util.TreeSet;

public class MyIP {

    // return ip address for which u need to do port forwarding
    public String getYourIp() {
        String defaultAddress = getDefaultGateWayAddress();
        String temp = defaultAddress.substring(0, 11);
        String ipToForward = "";
        TreeSet<String> ipAddrs = getIpAddressList();
        for (String tempIp : ipAddrs) {
            if (tempIp.contains(temp)) {
                ipToForward = tempIp;
                break;
            }
        }
        return ipToForward;
    }// ipForPortForwarding

    // get the ipaddress list
    private TreeSet<String> getIpAddressList() {
        TreeSet<String> ipAddrs = new TreeSet<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface
                    .getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface iface = interfaces.nextElement();
                // filters out 127.0.0.1 and inactive interfaces
                if (iface.isLoopback() || !iface.isUp())
                    continue;

                Enumeration<InetAddress> addresses = iface.getInetAddresses();
                while (addresses.hasMoreElements()) {

                    InetAddress addr = addresses.nextElement();

                    ipAddrs.add(addr.getHostAddress());

                }// 2 nd while
            }// 1 st while
        } catch (SocketException e) {
            // TODO Auto-generated catch block
            return null;
        }
        return ipAddrs;
    }// getIpAddressList

    // get default gateway address in java

    private String getDefaultGateWayAddress() {
        String defaultAddress = "";
        try {
            Process result = Runtime.getRuntime().exec("netstat -rn");
            BufferedReader output = new BufferedReader(new InputStreamReader(
                    result.getInputStream()));
            String line = output.readLine();
            while (line != null) {
                if (line.contains("0.0.0.0")) {

                    StringTokenizer stringTokenizer = new StringTokenizer(line);
                    stringTokenizer.nextElement();// first string is 0.0.0.0
                    stringTokenizer.nextElement();// second string is 0.0.0.0
                    defaultAddress = (String) stringTokenizer.nextElement(); // this is our default address
                    break;
                }
                line = output.readLine();
            }// while
        } catch (IOException e) {
            // TODO Auto-generated catch block
            return "Ошибка определения IP";
        }
        return defaultAddress;
    }// getDefaultAddress
    
    public String getDefaultIp() {
        String defaultAddress = "";
        try {
            Process result = Runtime.getRuntime().exec("netstat -rn");
            BufferedReader output = new BufferedReader(new InputStreamReader(
                    result.getInputStream()));
            String line = output.readLine();
            while (line != null) {
                if (line.contains("0.0.0.0")) {
                    StringTokenizer stringTokenizer = new StringTokenizer(line);
                    stringTokenizer.nextElement();// first string is 0.0.0.0
                    stringTokenizer.nextElement();// second string is 0.0.0.0
                    stringTokenizer.nextElement();// this is our default gate way
                    defaultAddress = (String) stringTokenizer.nextElement(); // this is our default IP
                    break;
                }
                line = output.readLine();
            }// while
        } catch (IOException e) {
            // TODO Auto-generated catch block
            return "Ошибка определения IP";
        }
        return defaultAddress;
    }// getDefaultAddress
}
