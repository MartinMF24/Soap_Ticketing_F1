package com.f1.ticketing.soap.dto;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlType;

@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "", propOrder = {
    "codigoConfirmacion",
    "stockActualizado"
})
@XmlRootElement(name = "liberarEntradasResponse", namespace = "http://f1.ticketing.soap/legacy")
public class LiberarEntradasResponse {

    @XmlElement(name = "codigoConfirmacion", namespace = "http://f1.ticketing.soap/legacy", required = true)
    private String codigoConfirmacion;

    @XmlElement(name = "stockActualizado", namespace = "http://f1.ticketing.soap/legacy", required = true)
    private int stockActualizado;

    public LiberarEntradasResponse() {
    }

    public LiberarEntradasResponse(String codigoConfirmacion, int stockActualizado) {
        this.codigoConfirmacion = codigoConfirmacion;
        this.stockActualizado = stockActualizado;
    }

    public String getCodigoConfirmacion() {
        return codigoConfirmacion;
    }

    public void setCodigoConfirmacion(String codigoConfirmacion) {
        this.codigoConfirmacion = codigoConfirmacion;
    }

    public int getStockActualizado() {
        return stockActualizado;
    }

    public void setStockActualizado(int stockActualizado) {
        this.stockActualizado = stockActualizado;
    }
}
