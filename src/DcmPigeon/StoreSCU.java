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
import java.util.logging.Level;
import java.util.logging.Logger;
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
 * Реализация Store SCU (Service Class User) для отправки DICOM объектов
 * @author Алексей Каракозов
 */
public class StoreSCU implements AutoCloseable {
    private static final Logger LOGGER = Logger.getLogger(StoreSCU.class.getName());
    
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
    private final ExecutorService executorService;
    private Device device;
    private Connection locConn;
    
    public StoreSCU(String lhost, int lport, String lae, String rhost, int rport, String rae, int priority) {
        this.lhost = lhost;
        this.lport = lport;
        this.lae = lae;
        this.rhost = rhost;
        this.rport = rport;
        this.rae = rae;
        this.priority = priority;
        this.executorService = Executors.newSingleThreadExecutor();
        initializeDevice();
    }
    
    private void initializeDevice() {
        device = new Device("store-scu-device");
        
        // Local connection
        locConn = new Connection();
        locConn.setHostname(lhost);
        locConn.setPort(lport);
        locConn.setProtocol(Connection.Protocol.DICOM);
        locConn.setInstalled(true);
        device.addConnection(locConn);
        
        // Local AE
        ApplicationEntity localAE = new ApplicationEntity();
        localAE.setAETitle(lae);
        localAE.setInstalled(true);
        localAE.addConnection(locConn);
        device.addApplicationEntity(localAE);
        
        device.setExecutor(executorService);
    }
    
    public void setAttributes(Attributes dataset) {
        this.dataset = dataset;
        transferSyntaxUid = this.dataset.getString(Tag.TransferSyntaxUID);
        if (transferSyntaxUid != null) {
            this.dataset.remove(Tag.TransferSyntaxUID);
        } else {
            transferSyntaxUid = UID.ImplicitVRLittleEndian; // Default transfer syntax
        }
    }
    
    public void setLocalPort(int lport) {
        this.lport = lport;
        if (locConn != null) {
            locConn.setPort(lport);
        }
    }
    
    public void setLocalHost(String lhost) {
        this.lhost = lhost;
        if (locConn != null) {
            locConn.setHostname(lhost);
        }
    }
    
    public void setMaxPDUlen(int maxPDUlen) {
        this.maxPDUlen = maxPDUlen;
    }
    
    public String store() {
        if (dataset == null) {
            return "Error: Dataset not set. Call setAttributes() first.";
        }
        
        if (dataset.getString(Tag.SOPClassUID) == null) {
            return "Error: SOP Class UID not found in dataset";
        }
        
        if (dataset.getString(Tag.SOPInstanceUID) == null) {
            return "Error: SOP Instance UID not found in dataset";
        }
        
        try {
            // Remote connection and AE
            Connection remConn = new Connection();
            remConn.setHostname(rhost);
            remConn.setPort(rport);
            remConn.setProtocol(Connection.Protocol.DICOM);
            remConn.setInstalled(true);
            
            ApplicationEntity remAE = new ApplicationEntity();
            remAE.setAETitle(rae);
            remAE.setInstalled(true);
            remAE.addConnection(remConn);
            
            // Association request
            AAssociateRQ asRQ = new AAssociateRQ(); 
            asRQ.setCallingAET(lae);
            asRQ.setCalledAET(rae);
            asRQ.setApplicationContext(UID.DICOMApplicationContext);    
            asRQ.setImplClassUID("1.2.40.0.13.1.3");
            asRQ.setImplVersionName("dcm4che-5.23.3");
            asRQ.setMaxPDULength(maxPDUlen);
            
            String sopClassUID = dataset.getString(Tag.SOPClassUID);
            asRQ.addPresentationContext(new PresentationContext(1, sopClassUID, transferSyntaxUid));
            
            ApplicationEntity localAE = device.getApplicationEntity(lae);
            if (localAE == null) {
                return "Error: Local AE not found";
            }
            
            Association as = localAE.connect(remConn, asRQ);
            DataWriterAdapter data = new DataWriterAdapter(dataset);
            
            DimseRSP rp = as.cstore(sopClassUID, 
                                   dataset.getString(Tag.SOPInstanceUID), 
                                   priority, 
                                   data, 
                                   transferSyntaxUid);
            
            rp.next();
            String status = rp.getCommand().getString(Tag.Status);
            
            as.release();
            return status;
            
        } catch (IOException | InterruptedException | IncompatibleConnectionException | GeneralSecurityException ex) {
            LOGGER.log(Level.SEVERE, "Store SCU operation failed", ex);
            return "Error: " + ex.getMessage();
        }
    }
    
    /**
     * Освобождает ресурсы
     */
    @Override
    public void close() {
        if (executorService != null && !executorService.isShutdown()) {
            executorService.shutdown();
        }
    }
    
    /**
     * Проверяет валидность настроек подключения
     */
    public boolean validateConfiguration() {
        if (lhost == null || lhost.trim().isEmpty()) {
            return false;
        }
        if (lport <= 0 || lport > 65535) {
            return false;
        }
        if (lae == null || lae.trim().isEmpty()) {
            return false;
        }
        if (rhost == null || rhost.trim().isEmpty()) {
            return false;
        }
        if (rport <= 0 || rport > 65535) {
            return false;
        }
        return !(rae == null || rae.trim().isEmpty());
    }
    
    /**
     * Возвращает информацию о конфигурации
     * @return 
     */
    public String getConfigurationInfo() {
        return String.format("Local: %s@%s:%d, Remote: %s@%s:%d, MaxPDU: %d", 
                lae, lhost, lport, rae, rhost, rport, maxPDUlen);
    }
}