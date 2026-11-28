package com.f1.ticketing.soap.service.impl;

import com.f1.ticketing.soap.dto.LiberarEntradasResponse;
import com.f1.ticketing.soap.exception.SinStockException;
import com.f1.ticketing.soap.exception.SinStockFault;
import com.f1.ticketing.soap.model.InventarioGrada;
import com.f1.ticketing.soap.repository.InventarioGradaRepository;
import com.f1.ticketing.soap.service.F1TicketingSoapService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.List;

@Service
public class F1TicketingSoapServiceImpl implements F1TicketingSoapService {

    private static final Logger log = LoggerFactory.getLogger(F1TicketingSoapServiceImpl.class);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final int MAX_CODIGO_EVENTO_LENGTH = 50;
    private static final int MAX_TRIBUNA_LENGTH = 100;

    private final InventarioGradaRepository inventarioGradaRepository;

    public F1TicketingSoapServiceImpl(InventarioGradaRepository inventarioGradaRepository) {
        this.inventarioGradaRepository = inventarioGradaRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public List<InventarioGrada> consultarDisponibilidad(String codigoEvento) {
        log.info("Consultando disponibilidad de gradas para el evento: {}", sanitizeForLog(codigoEvento));
        if (codigoEvento == null || codigoEvento.isBlank()) {
            return List.of();
        }
        String trimmedCodigo = codigoEvento.trim();
        if (trimmedCodigo.length() > MAX_CODIGO_EVENTO_LENGTH || containsControlChars(codigoEvento)) {
            log.warn("Código de evento rechazado por longitud o caracteres de control inválidos.");
            return List.of();
        }
        return inventarioGradaRepository.findByCodigoEvento(trimmedCodigo);
    }

    @Override
    @Transactional
    public String reservarEntradas(String codigoEvento, String tribuna, int cantidad) throws SinStockException {
        log.info("Intento de reserva para evento: {}, tribuna: {}, cantidad: {}",
                sanitizeForLog(codigoEvento), sanitizeForLog(tribuna), cantidad);

        if (cantidad <= 0) {
            String errorMsg = "La cantidad solicitada debe ser mayor a 0 (recibido: " + cantidad + ").";
            log.warn(errorMsg);
            throw new SinStockException(errorMsg, new SinStockFault(errorMsg, "ERR-CANTIDAD-INVALIDA"));
        }

        if (codigoEvento == null || codigoEvento.isBlank() || tribuna == null || tribuna.isBlank()) {
            String errorMsg = "El código de evento y el nombre de la tribuna no pueden estar vacíos.";
            log.warn(errorMsg);
            throw new SinStockException(errorMsg, new SinStockFault(errorMsg, "ERR-DATOS-INCOMPLETOS"));
        }

        String trimmedEvento = codigoEvento.trim();
        String trimmedTribuna = tribuna.trim();

        if (trimmedEvento.length() > MAX_CODIGO_EVENTO_LENGTH
                || trimmedTribuna.length() > MAX_TRIBUNA_LENGTH
                || containsControlChars(codigoEvento)
                || containsControlChars(tribuna)) {
            String errorMsg = "Los datos proporcionados exceden la longitud máxima permitida o contienen caracteres inválidos.";
            log.warn(errorMsg);
            throw new SinStockException(errorMsg, new SinStockFault(errorMsg, "ERR-DATOS-INVALIDOS"));
        }

        // Buscar la grada específica con bloqueo pesimista (PESSIMISTIC_WRITE) para evitar sobreventa por concurrencia
        InventarioGrada grada = inventarioGradaRepository
                .findByCodigoEventoAndTribunaForUpdate(trimmedEvento, trimmedTribuna)
                .orElseThrow(() -> {
                    String errorMsg = String.format("No se encontró la tribuna '%s' para el evento '%s'.",
                            sanitizeForLog(trimmedTribuna), sanitizeForLog(trimmedEvento));
                    log.warn(errorMsg);
                    return new SinStockException(errorMsg, new SinStockFault(errorMsg, "ERR-TRIBUNA-NO-ENCONTRADA"));
                });

        // Verificar si stock >= cantidad
        if (grada.getStock() < cantidad) {
            String errorMsg = String.format(
                    "Stock insuficiente para la tribuna '%s' en el evento '%s'. Stock disponible: %d, cantidad solicitada: %d.",
                    grada.getTribuna(), grada.getCodigoEvento(), grada.getStock(), cantidad
            );
            log.warn(errorMsg);
            throw new SinStockException(errorMsg, new SinStockFault(errorMsg, "ERR-STOCK-INSUFICIENTE"));
        }

        // Restar la cantidad y actualizar la base de datos
        grada.setStock(grada.getStock() - cantidad);
        inventarioGradaRepository.save(grada);

        // Generar código alfanumérico de confirmación criptográficamente seguro (ej. "TKT-99812")
        int randomSuffix = SECURE_RANDOM.nextInt(10000, 100000);
        String codigoConfirmacion = "TKT-" + randomSuffix;

        log.info("Reserva exitosa. Grada: {}, nuevo stock: {}, código de confirmación: {}",
                grada.getTribuna(), grada.getStock(), codigoConfirmacion);

        return codigoConfirmacion;
    }

    @Override
    @Transactional
    public LiberarEntradasResponse liberarEntradas(String codigoEvento, String tribuna, int cantidad) throws SinStockException {
        log.info("Intento de liberación para evento: {}, tribuna: {}, cantidad: {}",
                sanitizeForLog(codigoEvento), sanitizeForLog(tribuna), cantidad);

        if (cantidad <= 0) {
            String errorMsg = "La cantidad solicitada debe ser mayor a 0 (recibido: " + cantidad + ").";
            log.warn(errorMsg);
            throw new SinStockException(errorMsg, new SinStockFault(errorMsg, "ERR-CANTIDAD-INVALIDA"));
        }

        if (codigoEvento == null || codigoEvento.isBlank() || tribuna == null || tribuna.isBlank()) {
            String errorMsg = "El código de evento y el nombre de la tribuna no pueden estar vacíos.";
            log.warn(errorMsg);
            throw new SinStockException(errorMsg, new SinStockFault(errorMsg, "ERR-DATOS-INCOMPLETOS"));
        }

        String trimmedEvento = codigoEvento.trim();
        String trimmedTribuna = tribuna.trim();

        if (trimmedEvento.length() > MAX_CODIGO_EVENTO_LENGTH
                || trimmedTribuna.length() > MAX_TRIBUNA_LENGTH
                || containsControlChars(codigoEvento)
                || containsControlChars(tribuna)) {
            String errorMsg = "Los datos proporcionados exceden la longitud máxima permitida o contienen caracteres inválidos.";
            log.warn(errorMsg);
            throw new SinStockException(errorMsg, new SinStockFault(errorMsg, "ERR-DATOS-INVALIDOS"));
        }

        InventarioGrada grada = inventarioGradaRepository
                .findByCodigoEventoAndTribunaForUpdate(trimmedEvento, trimmedTribuna)
                .orElseThrow(() -> {
                    String errorMsg = String.format("No se encontró la tribuna '%s' para el evento '%s'.",
                            sanitizeForLog(trimmedTribuna), sanitizeForLog(trimmedEvento));
                    log.warn(errorMsg);
                    return new SinStockException(errorMsg, new SinStockFault(errorMsg, "ERR-TRIBUNA-NO-ENCONTRADA"));
                });

        int nuevoStock = grada.getStock() + cantidad;
        grada.setStock(nuevoStock);
        inventarioGradaRepository.save(grada);

        String codigoConfirmacion = "REL-" + SECURE_RANDOM.nextInt(10000, 100000);

        log.info("Liberación exitosa. Grada: {}, nuevo stock: {}, código de confirmación: {}",
                grada.getTribuna(), nuevoStock, codigoConfirmacion);

        return new LiberarEntradasResponse(codigoConfirmacion, nuevoStock);
    }

    private boolean containsControlChars(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isISOControl(c)) {
                return true;
            }
        }
        return false;
    }

    private String sanitizeForLog(String input) {
        if (input == null) {
            return "null";
        }
        String sanitized = input.replaceAll("[\\r\\n\\t\\p{Cntrl}]", "_");
        if (sanitized.length() > 100) {
            return sanitized.substring(0, 100) + "...";
        }
        return sanitized;
    }
}
