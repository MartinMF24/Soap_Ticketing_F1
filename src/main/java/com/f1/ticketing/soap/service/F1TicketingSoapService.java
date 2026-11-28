package com.f1.ticketing.soap.service;

import com.f1.ticketing.soap.dto.LiberarEntradasResponse;
import com.f1.ticketing.soap.exception.SinStockException;
import com.f1.ticketing.soap.model.InventarioGrada;

import java.util.List;

public interface F1TicketingSoapService {

    /**
     * Busca en la base de datos y retorna una lista de todas las gradas disponibles
     * para ese código de evento, incluyendo sus precios y stock actual.
     *
     * @param codigoEvento Código del evento F1 (ej. "F1-2026-SAO")
     * @return Lista de InventarioGrada disponibles
     */
    List<InventarioGrada> consultarDisponibilidad(String codigoEvento);

    /**
     * Reserva entradas para una grada específica de un evento.
     *
     * @param codigoEvento Código del evento F1 (ej. "F1-2026-SAO")
     * @param tribuna Nombre de la tribuna (ej. "Grandstand B (Recta)")
     * @param cantidad Cantidad de entradas a reservar
     * @return Código de confirmación alfanumérico (ej. "TKT-99812")
     * @throws SinStockException Si no hay stock suficiente, los datos son inválidos o la grada no existe
     */
    String reservarEntradas(String codigoEvento, String tribuna, int cantidad) throws SinStockException;

    /**
     * Libera entradas previamente reservadas para una grada específica de un evento (compensación).
     *
     * @param codigoEvento Código del evento F1 (ej. "F1-2026-SAO")
     * @param tribuna Nombre de la tribuna (ej. "Grandstand B (Recta)")
     * @param cantidad Cantidad de entradas a liberar
     * @return Respuesta con el código de confirmación (ej. "REL-99812") y el stock actualizado
     * @throws SinStockException Si los datos son inválidos o la grada no existe
     */
    LiberarEntradasResponse liberarEntradas(String codigoEvento, String tribuna, int cantidad) throws SinStockException;
}
