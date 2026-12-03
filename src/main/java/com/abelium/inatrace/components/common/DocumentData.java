package com.abelium.inatrace.components.common;

import com.abelium.inatrace.db.entities.common.Document;


public class DocumentData 
{
    public byte[] file;
    public Document data;
    
    public DocumentData(byte[] file, Document data) {
        this.file = file;
        this.data = data;
    }
}
