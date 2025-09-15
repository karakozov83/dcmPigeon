/*
 * @author Алексей Каракозов
 * 
 * 
 */
package DcmPigeon;

import java.io.Serializable;

/**
 *
 * @author Алексей
 */
public class DicomFile implements Serializable{
    int id;
    String name;
    public DicomFile(int id, String name){
        this.id = id;
        this.name = name;
    }   
    public int getId(){
        return id;
    }
    public String getName(){
        return name;
    }
}
