/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package DcmPigeon;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.dcm4che3.data.Attributes;
import org.dcm4che3.data.Tag;
import org.dcm4che3.data.UID;
import org.dcm4che3.net.ApplicationEntity;
import org.dcm4che3.net.Association;
import org.dcm4che3.net.Connection;
import org.dcm4che3.net.DataWriterAdapter;
import org.dcm4che3.net.Device;
import org.dcm4che3.net.DimseRSP;
import org.dcm4che3.net.IncompatibleConnectionException;
import org.dcm4che3.net.pdu.AAssociateRQ;
import org.dcm4che3.net.pdu.PresentationContext;

/**
 *
 * @author Алексей Каракозов
 * Реализация store scu  
 *
 * 
 */
public class StoreSCU {
        private String lhost;
        private int lport;
        private final String lae;
        private final String rhost;
        private final int rport;
        private final String rae;
        private int maxPDUlen = 16352;
        private final int priority;
        private Attributes dataset;
        private String transferSyntaxUid;
        
    public StoreSCU(String lhost, int lport, String lae, String rhost, int rport, String rae, int priority){
        this.lhost = lhost;
        this.lport = lport;
        this.lae = lae;
        this.rhost = rhost;
        this.rport = rport;
        this.rae = rae;
        this.priority = priority;
    }
    public void setAttributes(Attributes dataset){
        this.dataset = dataset;
        transferSyntaxUid = this.dataset.getString(Tag.TransferSyntaxUID);
        this.dataset.remove(Tag.TransferSyntaxUID);
    }
    public void setLocalPort(int lport){ //current application port 
        this.lport = lport;
    }
    public void setLocalHost(String lhost){
        this.lhost = lhost;
    }
    public void setMaxPDUlen (int maxPDUlen){ //current application maxPDUlen default = 16352
        this.maxPDUlen = maxPDUlen;
    }
    public String store(){
        ApplicationEntity localAE = new ApplicationEntity();
        localAE.setAETitle(lae);
        localAE.setInstalled(true);
               
        Connection locConn = new Connection();
        locConn.setHostname(lhost);
        locConn.setPort(lport);
        locConn.setProtocol(Connection.Protocol.DICOM);
        locConn.setInstalled(true);
        localAE.addConnection(locConn);
        
        ApplicationEntity remAE = new ApplicationEntity();
        remAE.setAETitle(rae);
        remAE.setInstalled(true);
        
        Connection remConn = new Connection();
        remConn.setHostname(rhost);
        remConn.setPort(rport);
        remConn.setProtocol(Connection.Protocol.DICOM);
        remConn.setInstalled(true);
        remAE.addConnection(remConn);
        
        //запрос ассоциации
        AAssociateRQ asRQ = new AAssociateRQ(); 
        asRQ.setCallingAET(lae);
        asRQ.setCalledAET(rae);
        asRQ.setApplicationContext(UID.DICOMApplicationContext);    
        asRQ.setImplClassUID("1.2.40.0.13.1.3");
        asRQ.setImplVersionName("dcm4che-5.23.3");
        asRQ.setMaxPDULength(maxPDUlen);
        asRQ.addPresentationContext(new PresentationContext(
            1, dataset.getString(Tag.SOPClassUID), transferSyntaxUid));
        Device device = new Device("device");
        device.addConnection(locConn);
        device.addApplicationEntity(localAE);
        
        ExecutorService executorService = Executors.newSingleThreadExecutor();
        device.setExecutor(executorService);
        
        try{
        Association as = localAE.connect(remConn, asRQ);//соединение с удаленным сервером
        DataWriterAdapter data = new DataWriterAdapter(dataset);//получение данных из атрибутов
        
        DimseRSP rp = as.cstore(dataset.getString(Tag.SOPClassUID), dataset.getString(Tag.SOPInstanceUID), priority, data, transferSyntaxUid); //рабочий запрос c-store
        rp.next();
        String status = rp.getCommand().getString(Tag.Status);
        as.release();
        executorService.shutdown();
        return status;
        }catch(IOException|InterruptedException|IncompatibleConnectionException|GeneralSecurityException ex){
            executorService.shutdown();
            return ex.getMessage();
        }
    }
    
}
