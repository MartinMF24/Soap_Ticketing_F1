package com.f1.ticketing.soap.exception;

import org.springframework.ws.soap.server.endpoint.annotation.FaultCode;
import org.springframework.ws.soap.server.endpoint.annotation.SoapFault;

@SoapFault(faultCode = FaultCode.CLIENT)
public class SinStockException extends Exception {

    private static final long serialVersionUID = 1L;

    private final SinStockFault faultInfo;

    public SinStockException(String message, SinStockFault faultInfo) {
        super(message);
        this.faultInfo = faultInfo;
    }

    public SinStockFault getFaultInfo() {
        return faultInfo;
    }
}
