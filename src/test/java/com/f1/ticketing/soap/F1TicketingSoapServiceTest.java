package com.f1.ticketing.soap;

import com.f1.ticketing.soap.dto.LiberarEntradasResponse;
import com.f1.ticketing.soap.exception.SinStockException;
import com.f1.ticketing.soap.model.InventarioGrada;
import com.f1.ticketing.soap.repository.InventarioGradaRepository;
import com.f1.ticketing.soap.service.F1TicketingSoapService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class F1TicketingSoapServiceTest {

    @Autowired
    private F1TicketingSoapService ticketingService;

    @Autowired
    private InventarioGradaRepository repository;

    @Test
    @DisplayName("Debe cargar las 76 gradas de las 19 carreras desde data.sql")
    void testTotalGradasCargadas() {
        long total = repository.count();
        assertEquals(76, total, "Debe haber 76 filas en inventario_grada provenientes de las 19 carreras");
    }

    @Test
    @DisplayName("consultarDisponibilidad: debe retornar las 4 gradas del evento Madrid F1-2026-MAD")
    void testConsultarDisponibilidadMadrid() {
        List<InventarioGrada> gradas = ticketingService.consultarDisponibilidad("F1-2026-MAD");

        assertNotNull(gradas);
        assertEquals(4, gradas.size(), "Madrid debe tener 4 tribunas");

        InventarioGrada paddock = gradas.stream()
                .filter(g -> g.getTribuna().equals("Paddock Club Madrid"))
                .findFirst()
                .orElse(null);

        assertNotNull(paddock);
        assertEquals("VIP", paddock.getCategoria());
        assertEquals(new BigDecimal("3500.00"), paddock.getPrecioUsd());
        assertEquals(500, paddock.getStock());
    }

    @Test
    @DisplayName("consultarDisponibilidad: debe retornar las gradas del evento São Paulo F1-2026-SAO")
    void testConsultarDisponibilidadSaoPaulo() {
        List<InventarioGrada> gradas = ticketingService.consultarDisponibilidad("F1-2026-SAO");

        assertNotNull(gradas);
        assertEquals(4, gradas.size(), "São Paulo debe tener 4 tribunas");
    }

    @Test
    @DisplayName("consultarDisponibilidad: entradas nulas, vacías, excesivas, CRLF o SQLi deben retornar lista vacía sin alterar BD")
    void testConsultarDisponibilidadEntradasInvalidasYSeguridad() {
        assertTrue(ticketingService.consultarDisponibilidad(null).isEmpty());
        assertTrue(ticketingService.consultarDisponibilidad("").isEmpty());
        assertTrue(ticketingService.consultarDisponibilidad("   ").isEmpty());

        // Intento de SQL Injection
        String sqliPayload = "' OR '1'='1'; DROP TABLE inventario_grada; --";
        assertTrue(ticketingService.consultarDisponibilidad(sqliPayload).isEmpty());
        assertEquals(76, repository.count(), "La base de datos debe mantener intactos sus 76 registros tras intento SQLi");

        // Exceso de longitud (> 50 chars)
        String longCode = "F1-2026-" + "A".repeat(60);
        assertTrue(ticketingService.consultarDisponibilidad(longCode).isEmpty());

        // Intento de Log Injection (CRLF)
        String crlfPayload = "F1-2026-MAD\r\n2026-11-14 INFO FAKE LOG ENTRY";
        assertTrue(ticketingService.consultarDisponibilidad(crlfPayload).isEmpty());
    }

    @Test
    @DisplayName("reservarEntradas: debe restar el stock y retornar código de confirmación alfanumérico TKT-xxxxx")
    void testReservarEntradasExitoso() throws SinStockException {
        String codigoEvento = "F1-2026-BAK";
        String tribuna = "Paddock Club Azerbaijan";
        int cantidad = 10;

        InventarioGrada antes = repository.findByCodigoEventoAndTribunaIgnoreCase(codigoEvento, tribuna).orElseThrow();
        int stockInicial = antes.getStock();

        try {
            String confirmacion = ticketingService.reservarEntradas(codigoEvento, tribuna, cantidad);

            assertNotNull(confirmacion);
            assertTrue(confirmacion.matches("^TKT-\\d{5}$"), "El código debe cumplir el formato TKT-XXXXX de 5 dígitos");

            InventarioGrada despues = repository.findByCodigoEventoAndTribunaIgnoreCase(codigoEvento, tribuna).orElseThrow();
            assertEquals(stockInicial - cantidad, despues.getStock(), "El stock debe haberse decrementado en la cantidad solicitada");
        } finally {
            InventarioGrada restaurar = repository.findByCodigoEventoAndTribunaIgnoreCase(codigoEvento, tribuna).orElseThrow();
            restaurar.setStock(stockInicial);
            repository.save(restaurar);
        }
    }

    @Test
    @DisplayName("reservarEntradas: debe lanzar SinStockException con ERR-CANTIDAD-INVALIDA para cantidades <= 0")
    void testReservarEntradasCantidadInvalida() {
        SinStockException exCero = assertThrows(SinStockException.class, () ->
                ticketingService.reservarEntradas("F1-2026-MAD", "Paddock Club Madrid", 0)
        );
        assertEquals("ERR-CANTIDAD-INVALIDA", exCero.getFaultInfo().getCodigoError());

        SinStockException exNegativa = assertThrows(SinStockException.class, () ->
                ticketingService.reservarEntradas("F1-2026-MAD", "Paddock Club Madrid", -5)
        );
        assertEquals("ERR-CANTIDAD-INVALIDA", exNegativa.getFaultInfo().getCodigoError());
    }

    @Test
    @DisplayName("reservarEntradas: debe lanzar SinStockException con ERR-DATOS-INCOMPLETOS cuando evento o tribuna son nulos o vacíos")
    void testReservarEntradasDatosIncompletos() {
        SinStockException exNullEvento = assertThrows(SinStockException.class, () ->
                ticketingService.reservarEntradas(null, "Paddock Club Madrid", 1)
        );
        assertEquals("ERR-DATOS-INCOMPLETOS", exNullEvento.getFaultInfo().getCodigoError());

        SinStockException exBlankTribuna = assertThrows(SinStockException.class, () ->
                ticketingService.reservarEntradas("F1-2026-MAD", "   ", 1)
        );
        assertEquals("ERR-DATOS-INCOMPLETOS", exBlankTribuna.getFaultInfo().getCodigoError());
    }

    @Test
    @DisplayName("reservarEntradas: debe rechazar entradas con longitud excesiva o caracteres de control (ERR-DATOS-INVALIDOS)")
    void testReservarEntradasDatosInvalidosYControlChars() {
        String longEvento = "E".repeat(55);
        SinStockException exLongEvento = assertThrows(SinStockException.class, () ->
                ticketingService.reservarEntradas(longEvento, "Paddock Club Madrid", 1)
        );
        assertEquals("ERR-DATOS-INVALIDOS", exLongEvento.getFaultInfo().getCodigoError());

        String longTribuna = "T".repeat(105);
        SinStockException exLongTribuna = assertThrows(SinStockException.class, () ->
                ticketingService.reservarEntradas("F1-2026-MAD", longTribuna, 1)
        );
        assertEquals("ERR-DATOS-INVALIDOS", exLongTribuna.getFaultInfo().getCodigoError());

        SinStockException exCrlf = assertThrows(SinStockException.class, () ->
                ticketingService.reservarEntradas("F1-2026-MAD\r\nInjected", "Paddock Club Madrid", 1)
        );
        assertEquals("ERR-DATOS-INVALIDOS", exCrlf.getFaultInfo().getCodigoError());

        SinStockException exNullByte = assertThrows(SinStockException.class, () ->
                ticketingService.reservarEntradas("F1-2026-MAD", "Paddock\0Club", 1)
        );
        assertEquals("ERR-DATOS-INVALIDOS", exNullByte.getFaultInfo().getCodigoError());
    }

    @Test
    @DisplayName("reservarEntradas: debe resistir intentos de SQL Injection sin alterar el inventario")
    void testReservarEntradasSqlInjection() {
        SinStockException ex = assertThrows(SinStockException.class, () ->
                ticketingService.reservarEntradas("F1-2026-MAD", "' OR '1'='1", 1)
        );
        assertEquals("ERR-TRIBUNA-NO-ENCONTRADA", ex.getFaultInfo().getCodigoError());
        assertEquals(76, repository.count());
    }

    @Test
    @DisplayName("reservarEntradas: debe lanzar SinStockException cuando la cantidad supera el stock disponible")
    void testReservarEntradasSinStock() {
        String codigoEvento = "F1-2026-SIN";
        String tribuna = "Singapore Paddock Club";
        int cantidadExcesiva = 999999;

        SinStockException ex = assertThrows(SinStockException.class, () ->
                ticketingService.reservarEntradas(codigoEvento, tribuna, cantidadExcesiva)
        );

        assertTrue(ex.getMessage().contains("Stock insuficiente"));
        assertNotNull(ex.getFaultInfo());
        assertEquals("ERR-STOCK-INSUFICIENTE", ex.getFaultInfo().getCodigoError());
    }

    @Test
    @DisplayName("reservarEntradas: debe lanzar SinStockException con ERR-TRIBUNA-NO-ENCONTRADA si la tribuna no existe")
    void testReservarEntradasTribunaNoExiste() {
        SinStockException ex = assertThrows(SinStockException.class, () ->
                ticketingService.reservarEntradas("F1-2026-MAD", "Tribuna Fantasma", 2)
        );
        assertEquals("ERR-TRIBUNA-NO-ENCONTRADA", ex.getFaultInfo().getCodigoError());
    }

    @Test
    @DisplayName("Concurrencia: Bloqueo pesimista debe evitar condiciones de carrera y sobreventa (Overselling)")
    void testReservarEntradasConcurrenciaSinSobreventa() throws Exception {
        String codigoEvento = "F1-2026-MAD";
        String tribuna = "Paddock Club Madrid";
        InventarioGrada gradaInicial = repository.findByCodigoEventoAndTribunaIgnoreCase(codigoEvento, tribuna).orElseThrow();
        int stockOriginal = gradaInicial.getStock();

        // Configuramos un stock limitado de 50 entradas para que 20 hilos compitan pidiendo 5 cada uno (total demandado = 100)
        gradaInicial.setStock(50);
        repository.saveAndFlush(gradaInicial);

        int numThreads = 20;
        int cantidadPorHilo = 5;
        ExecutorService executor = Executors.newFixedThreadPool(numThreads);
        CountDownLatch readyLatch = new CountDownLatch(numThreads);
        CountDownLatch startLatch = new CountDownLatch(1);
        AtomicInteger reservasExitosas = new AtomicInteger(0);
        AtomicInteger rechazosSinStock = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < numThreads; i++) {
                futures.add(executor.submit(() -> {
                    readyLatch.countDown();
                    try {
                        startLatch.await();
                        ticketingService.reservarEntradas(codigoEvento, tribuna, cantidadPorHilo);
                        reservasExitosas.incrementAndGet();
                    } catch (SinStockException e) {
                        if ("ERR-STOCK-INSUFICIENTE".equals(e.getFaultInfo().getCodigoError())) {
                            rechazosSinStock.incrementAndGet();
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }));
            }

            readyLatch.await(5, TimeUnit.SECONDS);
            startLatch.countDown(); // Desata todas las peticiones simultáneamente

            for (Future<?> future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }

            InventarioGrada gradaFinal = repository.findByCodigoEventoAndTribunaIgnoreCase(codigoEvento, tribuna).orElseThrow();
            assertEquals(10, reservasExitosas.get(), "Exactamente 10 hilos deben lograr reservar 5 entradas cada uno (50 total)");
            assertEquals(10, rechazosSinStock.get(), "Exactamente 10 hilos deben ser rechazados por falta de stock");
            assertEquals(0, gradaFinal.getStock(), "El stock final debe ser exactamente 0 y nunca negativo");
        } finally {
            executor.shutdownNow();
            InventarioGrada restaurar = repository.findByCodigoEventoAndTribunaIgnoreCase(codigoEvento, tribuna).orElseThrow();
            restaurar.setStock(stockOriginal);
            repository.saveAndFlush(restaurar);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, -50})
    @DisplayName("reservarEntradas (parametrizado): cantidades <= 0 lanzan ERR-CANTIDAD-INVALIDA")
    void testReservarEntradasCantidadesInvalidasParam(int cantidadInvalida) {
        SinStockException ex = assertThrows(SinStockException.class, () ->
                ticketingService.reservarEntradas("F1-2026-MAD", "Paddock Club Madrid", cantidadInvalida)
        );
        assertEquals("ERR-CANTIDAD-INVALIDA", ex.getFaultInfo().getCodigoError());
    }

    @ParameterizedTest
    @CsvSource(value = {
            "NULL, Paddock Club Madrid",
            "'', Paddock Club Madrid",
            "'   ', Paddock Club Madrid",
            "F1-2026-MAD, NULL",
            "F1-2026-MAD, ''",
            "F1-2026-MAD, '   '"
    }, nullValues = "NULL")
    @DisplayName("reservarEntradas (parametrizado): evento o tribuna nulos/vacíos lanzan ERR-DATOS-INCOMPLETOS")
    void testReservarEntradasDatosIncompletosParam(String evento, String tribuna) {
        SinStockException ex = assertThrows(SinStockException.class, () ->
                ticketingService.reservarEntradas(evento, tribuna, 2)
        );
        assertEquals("ERR-DATOS-INCOMPLETOS", ex.getFaultInfo().getCodigoError());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "F1-2026-MAD\r", "F1-2026-MAD\n", "F1-2026-MAD\u0000"})
    @DisplayName("consultarDisponibilidad (parametrizado): nulos, vacíos o caracteres de control retornan lista vacía")
    void testConsultarDisponibilidadInvalidosParam(String codigoEvento) {
        assertTrue(ticketingService.consultarDisponibilidad(codigoEvento).isEmpty());
    }

    @Test
    @DisplayName("liberarEntradas: debe incrementar el stock y retornar código REL-xxxxx")
    void testLiberarEntradasExitoso() throws SinStockException {
        String codigoEvento = "F1-2026-BAK";
        String tribuna = "Absheron Grandstand";
        int cantidad = 7;

        InventarioGrada antes = repository.findByCodigoEventoAndTribunaIgnoreCase(codigoEvento, tribuna).orElseThrow();
        int stockInicial = antes.getStock();

        try {
            LiberarEntradasResponse response = ticketingService.liberarEntradas(codigoEvento, tribuna, cantidad);

            assertNotNull(response);
            assertNotNull(response.getCodigoConfirmacion());
            assertTrue(response.getCodigoConfirmacion().matches("^REL-\\d{5}$"),
                    "El código debe cumplir el formato REL-XXXXX de 5 dígitos");
            assertEquals(stockInicial + cantidad, response.getStockActualizado());

            InventarioGrada despues = repository.findByCodigoEventoAndTribunaIgnoreCase(codigoEvento, tribuna).orElseThrow();
            assertEquals(stockInicial + cantidad, despues.getStock());
        } finally {
            InventarioGrada restaurar = repository.findByCodigoEventoAndTribunaIgnoreCase(codigoEvento, tribuna).orElseThrow();
            restaurar.setStock(stockInicial);
            repository.save(restaurar);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, -50})
    @DisplayName("liberarEntradas (parametrizado): cantidades <= 0 lanzan ERR-CANTIDAD-INVALIDA")
    void testLiberarEntradasCantidadesInvalidasParam(int cantidadInvalida) {
        SinStockException ex = assertThrows(SinStockException.class, () ->
                ticketingService.liberarEntradas("F1-2026-MAD", "Paddock Club Madrid", cantidadInvalida)
        );
        assertEquals("ERR-CANTIDAD-INVALIDA", ex.getFaultInfo().getCodigoError());
    }

    @ParameterizedTest
    @CsvSource(value = {
            "NULL, Paddock Club Madrid",
            "'', Paddock Club Madrid",
            "'   ', Paddock Club Madrid",
            "F1-2026-MAD, NULL",
            "F1-2026-MAD, ''",
            "F1-2026-MAD, '   '"
    }, nullValues = "NULL")
    @DisplayName("liberarEntradas (parametrizado): evento o tribuna nulos/vacíos lanzan ERR-DATOS-INCOMPLETOS")
    void testLiberarEntradasDatosIncompletosParam(String evento, String tribuna) {
        SinStockException ex = assertThrows(SinStockException.class, () ->
                ticketingService.liberarEntradas(evento, tribuna, 2)
        );
        assertEquals("ERR-DATOS-INCOMPLETOS", ex.getFaultInfo().getCodigoError());
    }

    @Test
    @DisplayName("liberarEntradas: rechaza longitud excesiva o caracteres de control con ERR-DATOS-INVALIDOS")
    void testLiberarEntradasDatosInvalidos() {
        String longEvento = "E".repeat(51);
        SinStockException exLongEvento = assertThrows(SinStockException.class, () ->
                ticketingService.liberarEntradas(longEvento, "Paddock Club Madrid", 1)
        );
        assertEquals("ERR-DATOS-INVALIDOS", exLongEvento.getFaultInfo().getCodigoError());

        String longTribuna = "T".repeat(101);
        SinStockException exLongTribuna = assertThrows(SinStockException.class, () ->
                ticketingService.liberarEntradas("F1-2026-MAD", longTribuna, 1)
        );
        assertEquals("ERR-DATOS-INVALIDOS", exLongTribuna.getFaultInfo().getCodigoError());

        SinStockException exCtrlEvento = assertThrows(SinStockException.class, () ->
                ticketingService.liberarEntradas("F1-2026-MAD\n", "Paddock Club Madrid", 1)
        );
        assertEquals("ERR-DATOS-INVALIDOS", exCtrlEvento.getFaultInfo().getCodigoError());

        SinStockException exCtrlTribuna = assertThrows(SinStockException.class, () ->
                ticketingService.liberarEntradas("F1-2026-MAD", "Paddock\u0000Club", 1)
        );
        assertEquals("ERR-DATOS-INVALIDOS", exCtrlTribuna.getFaultInfo().getCodigoError());
    }

    @Test
    @DisplayName("liberarEntradas: lanza ERR-TRIBUNA-NO-ENCONTRADA si la tribuna no existe")
    void testLiberarEntradasTribunaNoEncontrada() {
        SinStockException ex = assertThrows(SinStockException.class, () ->
                ticketingService.liberarEntradas("F1-2026-MAD", "Tribuna Inexistente", 2)
        );
        assertEquals("ERR-TRIBUNA-NO-ENCONTRADA", ex.getFaultInfo().getCodigoError());
    }

    @Test
    @DisplayName("reservarEntradas: longitudes exactas de frontera (50 evento, 100 tribuna) pasan validación y buscan en BD")
    void testReservarEntradasLongitudesExactasFrontera() {
        String exactEvento50 = "E".repeat(50);
        SinStockException exEvento50 = assertThrows(SinStockException.class, () ->
                ticketingService.reservarEntradas(exactEvento50, "Paddock Club Madrid", 1)
        );
        assertEquals("ERR-TRIBUNA-NO-ENCONTRADA", exEvento50.getFaultInfo().getCodigoError());

        String exactTribuna100 = "T".repeat(100);
        SinStockException exTribuna100 = assertThrows(SinStockException.class, () ->
                ticketingService.reservarEntradas("F1-2026-MAD", exactTribuna100, 1)
        );
        assertEquals("ERR-TRIBUNA-NO-ENCONTRADA", exTribuna100.getFaultInfo().getCodigoError());
    }

    @Test
    @DisplayName("liberarEntradas: longitudes exactas de frontera (50 evento, 100 tribuna) pasan validación y buscan en BD")
    void testLiberarEntradasLongitudesExactasFrontera() {
        String exactEvento50 = "E".repeat(50);
        SinStockException exEvento50 = assertThrows(SinStockException.class, () ->
                ticketingService.liberarEntradas(exactEvento50, "Paddock Club Madrid", 1)
        );
        assertEquals("ERR-TRIBUNA-NO-ENCONTRADA", exEvento50.getFaultInfo().getCodigoError());

        String exactTribuna100 = "T".repeat(100);
        SinStockException exTribuna100 = assertThrows(SinStockException.class, () ->
                ticketingService.liberarEntradas("F1-2026-MAD", exactTribuna100, 1)
        );
        assertEquals("ERR-TRIBUNA-NO-ENCONTRADA", exTribuna100.getFaultInfo().getCodigoError());
    }
}
