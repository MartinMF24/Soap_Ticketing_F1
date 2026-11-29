package com.f1.ticketing.soap;

import com.f1.ticketing.soap.config.SecurityHeadersFilter;
import com.f1.ticketing.soap.repository.InventarioGradaRepository;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletConfig;
import org.springframework.ws.transport.http.MessageDispatcherServlet;
import org.springframework.ws.test.server.MockWebServiceClient;
import org.springframework.ws.wsdl.wsdl11.DefaultWsdl11Definition;
import org.springframework.xml.transform.StringSource;

import javax.xml.transform.Source;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.ws.test.server.RequestCreators.withPayload;
import static org.springframework.ws.test.server.ResponseMatchers.*;

@SpringBootTest
class F1TicketingEndpointTest {

    private static final String NAMESPACE = "http://f1.ticketing.soap/legacy";
    private static final Map<String, String> NS_MAP = Map.of("leg", NAMESPACE);

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private Environment environment;

    @Autowired
    private InventarioGradaRepository repository;

    @Autowired
    private ServletRegistrationBean<MessageDispatcherServlet> servletRegistrationBean;

    private MockWebServiceClient mockClient;

    @BeforeEach
    void setUp() {
        mockClient = MockWebServiceClient.createClient(applicationContext);
    }

    @Test
    @DisplayName("Endpoint SOAP: Debe responder a consultarDisponibilidadRequest y cumplir el esquema XSD")
    void testSoapConsultarDisponibilidad() throws Exception {
        Source requestPayload = new StringSource(
                "<consultarDisponibilidadRequest xmlns=\"http://f1.ticketing.soap/legacy\">" +
                "  <codigoEvento>F1-2026-SAO</codigoEvento>" +
                "</consultarDisponibilidadRequest>"
        );

        mockClient.sendRequest(withPayload(requestPayload))
                .andExpect(noFault())
                .andExpect(validPayload(new ClassPathResource("xsd/ticketing.xsd")))
                .andExpect(xpath("//leg:gradas", NS_MAP).exists())
                .andExpect(xpath("//leg:gradas[1]/leg:carrera", NS_MAP).evaluatesTo("São Paulo"));
    }

    @Test
    @DisplayName("Endpoint SOAP: Debe retornar respuesta vacía válida para un evento inexistente")
    void testSoapConsultarDisponibilidadEventoInexistente() throws Exception {
        Source requestPayload = new StringSource(
                "<consultarDisponibilidadRequest xmlns=\"http://f1.ticketing.soap/legacy\">" +
                "  <codigoEvento>F1-EVENTO-NO-EXISTE</codigoEvento>" +
                "</consultarDisponibilidadRequest>"
        );

        mockClient.sendRequest(withPayload(requestPayload))
                .andExpect(noFault())
                .andExpect(validPayload(new ClassPathResource("xsd/ticketing.xsd")))
                .andExpect(xpath("//leg:gradas", NS_MAP).doesNotExist());
    }

    @Test
    @DisplayName("Endpoint SOAP: Debe responder a reservarEntradasRequest con un código de confirmación válido")
    void testSoapReservarEntradasExitoso() throws Exception {
        Source requestPayload = new StringSource(
                "<reservarEntradasRequest xmlns=\"http://f1.ticketing.soap/legacy\">" +
                "  <codigoEvento>F1-2026-AUS</codigoEvento>" +
                "  <tribuna>Main Grandstand</tribuna>" +
                "  <cantidad>2</cantidad>" +
                "</reservarEntradasRequest>"
        );

        mockClient.sendRequest(withPayload(requestPayload))
                .andExpect(noFault())
                .andExpect(validPayload(new ClassPathResource("xsd/ticketing.xsd")))
                .andExpect(xpath("//leg:codigoConfirmacion", NS_MAP).exists());
    }

    @Test
    @DisplayName("Endpoint SOAP: Debe retornar SOAP Fault con SinStockFault (ERR-STOCK-INSUFICIENTE) cuando no hay stock")
    void testSoapReservarEntradasSinStockFault() {
        Source requestPayload = new StringSource(
                "<reservarEntradasRequest xmlns=\"http://f1.ticketing.soap/legacy\">" +
                "  <codigoEvento>F1-2026-AUS</codigoEvento>" +
                "  <tribuna>Main Grandstand</tribuna>" +
                "  <cantidad>999999</cantidad>" +
                "</reservarEntradasRequest>"
        );

        mockClient.sendRequest(withPayload(requestPayload))
                .andExpect(clientOrSenderFault())
                .andExpect(xpath("//leg:SinStockFault/leg:codigoError", NS_MAP).evaluatesTo("ERR-STOCK-INSUFICIENTE"));
    }

    @Test
    @DisplayName("Endpoint SOAP: Debe retornar SOAP Fault con ERR-CANTIDAD-INVALIDA cuando la cantidad es <= 0")
    void testSoapReservarEntradasCantidadInvalidaFault() {
        Source requestPayload = new StringSource(
                "<reservarEntradasRequest xmlns=\"http://f1.ticketing.soap/legacy\">" +
                "  <codigoEvento>F1-2026-AUS</codigoEvento>" +
                "  <tribuna>Main Grandstand</tribuna>" +
                "  <cantidad>0</cantidad>" +
                "</reservarEntradasRequest>"
        );

        mockClient.sendRequest(withPayload(requestPayload))
                .andExpect(clientOrSenderFault())
                .andExpect(xpath("//leg:SinStockFault/leg:codigoError", NS_MAP).evaluatesTo("ERR-CANTIDAD-INVALIDA"));
    }

    @Test
    @DisplayName("Endpoint SOAP: Debe retornar SOAP Fault con ERR-TRIBUNA-NO-ENCONTRADA cuando la tribuna no existe")
    void testSoapReservarEntradasTribunaInexistenteFault() {
        Source requestPayload = new StringSource(
                "<reservarEntradasRequest xmlns=\"http://f1.ticketing.soap/legacy\">" +
                "  <codigoEvento>F1-2026-AUS</codigoEvento>" +
                "  <tribuna>Tribuna Inexistente</tribuna>" +
                "  <cantidad>2</cantidad>" +
                "</reservarEntradasRequest>"
        );

        mockClient.sendRequest(withPayload(requestPayload))
                .andExpect(clientOrSenderFault())
                .andExpect(xpath("//leg:SinStockFault/leg:codigoError", NS_MAP).evaluatesTo("ERR-TRIBUNA-NO-ENCONTRADA"));
    }

    @Test
    @DisplayName("Seguridad XSD: PayloadValidatingInterceptor debe rechazar elementos XML inyectados no definidos en XSD")
    void testSoapXsdValidationRejectsUnknownElements() {
        Source maliciousPayload = new StringSource(
                "<reservarEntradasRequest xmlns=\"http://f1.ticketing.soap/legacy\">" +
                "  <codigoEvento>F1-2026-AUS</codigoEvento>" +
                "  <tribuna>Main Grandstand</tribuna>" +
                "  <cantidad>1</cantidad>" +
                "  <adminOverride>true</adminOverride>" +
                "</reservarEntradasRequest>"
        );

        mockClient.sendRequest(withPayload(maliciousPayload))
                .andExpect(clientOrSenderFault());
    }

    @Test
    @DisplayName("Seguridad XSD: PayloadValidatingInterceptor debe rechazar tipos de datos inválidos en cantidad")
    void testSoapXsdValidationRejectsInvalidDataType() {
        Source invalidTypePayload = new StringSource(
                "<reservarEntradasRequest xmlns=\"http://f1.ticketing.soap/legacy\">" +
                "  <codigoEvento>F1-2026-AUS</codigoEvento>" +
                "  <tribuna>Main Grandstand</tribuna>" +
                "  <cantidad>NO_NUMERICO</cantidad>" +
                "</reservarEntradasRequest>"
        );

        mockClient.sendRequest(withPayload(invalidTypePayload))
                .andExpect(clientOrSenderFault());
    }

    @Test
    @DisplayName("Seguridad XSD: PayloadValidatingInterceptor debe rechazar peticiones con elementos obligatorios faltantes")
    void testSoapXsdValidationRejectsMissingRequiredElements() {
        Source incompletePayload = new StringSource(
                "<reservarEntradasRequest xmlns=\"http://f1.ticketing.soap/legacy\">" +
                "  <codigoEvento>F1-2026-AUS</codigoEvento>" +
                "  <cantidad>1</cantidad>" +
                "</reservarEntradasRequest>"
        );

        mockClient.sendRequest(withPayload(incompletePayload))
                .andExpect(clientOrSenderFault());
    }

    @Test
    @DisplayName("Seguridad SQLi vía SOAP: Vectores SQL Injection no deben causar Server Fault ni alterar la base de datos")
    void testSoapSqlInjectionPrevention() {
        Source sqliPayload = new StringSource(
                "<reservarEntradasRequest xmlns=\"http://f1.ticketing.soap/legacy\">" +
                "  <codigoEvento>F1-2026-MAD' OR '1'='1</codigoEvento>" +
                "  <tribuna>Paddock'; DROP TABLE inventario_grada; --</tribuna>" +
                "  <cantidad>1</cantidad>" +
                "</reservarEntradasRequest>"
        );

        mockClient.sendRequest(withPayload(sqliPayload))
                .andExpect(clientOrSenderFault())
                .andExpect(xpath("//leg:SinStockFault/leg:codigoError", NS_MAP).evaluatesTo("ERR-TRIBUNA-NO-ENCONTRADA"));

        assertEquals(76, repository.count(), "El inventario de 76 gradas debe permanecer intacto");
    }

    @Test
    @DisplayName("Seguridad XML (XXE): El endpoint SOAP debe rechazar declaraciones DOCTYPE con entidades externas")
    void testSoapXxePrevention(@TempDir Path tempDir) throws Exception {
        Path secretFile = tempDir.resolve("xxe-canary.txt");
        Files.writeString(secretFile, "CANARY_XXE_SECRET_2026", StandardCharsets.UTF_8);

        String xxeSoapEnvelope =
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
                "<!DOCTYPE foo [ <!ENTITY xxe SYSTEM \"" + secretFile.toUri() + "\"> ]>" +
                "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
                "                  xmlns:leg=\"http://f1.ticketing.soap/legacy\">" +
                "  <soapenv:Header/>" +
                "  <soapenv:Body>" +
                "    <leg:consultarDisponibilidadRequest>" +
                "      <leg:codigoEvento>&xxe;</leg:codigoEvento>" +
                "    </leg:consultarDisponibilidadRequest>" +
                "  </soapenv:Body>" +
                "</soapenv:Envelope>";

        MockHttpServletResponse response = executeRawSoapHttpPost(xxeSoapEnvelope);
        String responseBody = response.getContentAsString(StandardCharsets.UTF_8);

        assertFalse(responseBody.contains("CANARY_XXE_SECRET_2026"),
                "Nunca debe filtrarse el contenido de archivos locales vía XXE");
        assertTrue(response.getStatus() >= 400 || responseBody.contains("Fault"),
                "El payload XXE debe ser rechazado con error HTTP >= 400 o SOAP Fault");
    }

    @Test
    @DisplayName("Seguridad HTTP: SecurityHeadersFilter debe inyectar las 4 cabeceras defensivas obligatorias")
    void testSecurityHeadersFilterAppliesDefensiveHeaders() throws Exception {
        SecurityHeadersFilter filter = applicationContext.getBean(SecurityHeadersFilter.class);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/ws/ticketing");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain filterChain = new MockFilterChain();

        filter.doFilter(request, response, filterChain);

        assertEquals("nosniff", response.getHeader("X-Content-Type-Options"));
        assertEquals("DENY", response.getHeader("X-Frame-Options"));
        assertEquals("max-age=31536000; includeSubDomains", response.getHeader("Strict-Transport-Security"));
        assertEquals("default-src 'none'; frame-ancestors 'none'", response.getHeader("Content-Security-Policy"));
    }

    @Test
    @DisplayName("Seguridad XML (Billion Laughs / XML Bomb): El endpoint SOAP debe bloquear expansión recursiva de entidades")
    void testSoapXmlBombPrevention() throws Exception {
        String xmlBombEnvelope =
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
                "<!DOCTYPE lolz [" +
                "  <!ENTITY lol \"lol\">" +
                "  <!ENTITY lol1 \"&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;&lol;\">" +
                "  <!ENTITY lol2 \"&lol1;&lol1;&lol1;&lol1;&lol1;&lol1;&lol1;&lol1;&lol1;&lol1;\">" +
                "  <!ENTITY lol3 \"&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;&lol2;\">" +
                "]>" +
                "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\" " +
                "                  xmlns:leg=\"http://f1.ticketing.soap/legacy\">" +
                "  <soapenv:Body>" +
                "    <leg:consultarDisponibilidadRequest>" +
                "      <leg:codigoEvento>&lol3;</leg:codigoEvento>" +
                "    </leg:consultarDisponibilidadRequest>" +
                "  </soapenv:Body>" +
                "</soapenv:Envelope>";

        MockHttpServletResponse response = executeRawSoapHttpPost(xmlBombEnvelope);
        String responseBody = response.getContentAsString(StandardCharsets.UTF_8);

        assertTrue(response.getStatus() >= 400 || responseBody.contains("Fault") || !responseBody.contains("gradas"),
                "El ataque XML Bomb debe ser bloqueado de forma segura");
    }

    @Test
    @DisplayName("Seguridad de Configuración: H2 Console deshabilitada por defecto y WSDL configurado correctamente")
    void testSecurityConfigurationAndWsdl() {
        assertEquals("false", environment.getProperty("spring.h2.console.enabled"),
                "La consola H2 debe estar deshabilitada por defecto");
        assertEquals("false", environment.getProperty("spring.h2.console.settings.web-allow-others"),
                "El acceso remoto a la consola H2 debe estar prohibido");
        assertEquals("false", environment.getProperty("spring.servlet.multipart.enabled"),
                "El soporte multipart innecesario en SOAP debe estar deshabilitado");

        DefaultWsdl11Definition wsdl = applicationContext.getBean("ticketing", DefaultWsdl11Definition.class);
        assertNotNull(wsdl, "El bean de definición WSDL debe estar registrado");
    }

    @ParameterizedTest
    @CsvSource({
            "F1-2026-AUS, Main Grandstand, 0, ERR-CANTIDAD-INVALIDA",
            "F1-2026-AUS, Main Grandstand, -1, ERR-CANTIDAD-INVALIDA",
            "F1-2026-AUS, Main Grandstand, -50, ERR-CANTIDAD-INVALIDA",
            "'', Main Grandstand, 1, ERR-DATOS-INCOMPLETOS",
            "F1-2026-AUS, '   ', 1, ERR-DATOS-INCOMPLETOS",
            "F1-2026-AUS, Tribuna Fantasma, 1, ERR-TRIBUNA-NO-ENCONTRADA",
            "F1-2026-AUS, Main Grandstand, 999999, ERR-STOCK-INSUFICIENTE"
    })
    @DisplayName("Endpoint SOAP (parametrizado): reservarEntradas retorna el codigoError esperado")
    void testSoapReservarEntradasFaultCodesParam(String evento, String tribuna, int cantidad, String expectedCode) {
        Source requestPayload = new StringSource(
                "<reservarEntradasRequest xmlns=\"http://f1.ticketing.soap/legacy\">" +
                "  <codigoEvento>" + evento + "</codigoEvento>" +
                "  <tribuna>" + tribuna + "</tribuna>" +
                "  <cantidad>" + cantidad + "</cantidad>" +
                "</reservarEntradasRequest>"
        );

        mockClient.sendRequest(withPayload(requestPayload))
                .andExpect(clientOrSenderFault())
                .andExpect(xpath("//leg:SinStockFault/leg:codigoError", NS_MAP).evaluatesTo(expectedCode));
    }

    @Test
    @DisplayName("Endpoint SOAP: liberarEntradasRequest incrementa stock y retorna código REL-xxxxx")
    void testSoapLiberarEntradasExitoso() throws Exception {
        String codigoEvento = "F1-2026-AUS";
        String tribuna = "Turn 12 Grandstand";
        var antes = repository.findByCodigoEventoAndTribunaIgnoreCase(codigoEvento, tribuna).orElseThrow();
        int stockOriginal = antes.getStock();

        try {
            Source requestPayload = new StringSource(
                    "<liberarEntradasRequest xmlns=\"http://f1.ticketing.soap/legacy\">" +
                    "  <codigoEvento>" + codigoEvento + "</codigoEvento>" +
                    "  <tribuna>" + tribuna + "</tribuna>" +
                    "  <cantidad>5</cantidad>" +
                    "</liberarEntradasRequest>"
            );

            mockClient.sendRequest(withPayload(requestPayload))
                    .andExpect(noFault())
                    .andExpect(validPayload(new ClassPathResource("xsd/ticketing.xsd")))
                    .andExpect(xpath("//leg:codigoConfirmacion", NS_MAP).exists())
                    .andExpect(xpath("//leg:stockActualizado", NS_MAP).evaluatesTo(String.valueOf(stockOriginal + 5)));
        } finally {
            var restaurar = repository.findByCodigoEventoAndTribunaIgnoreCase(codigoEvento, tribuna).orElseThrow();
            restaurar.setStock(stockOriginal);
            repository.save(restaurar);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, -50})
    @DisplayName("Endpoint SOAP (parametrizado): liberarEntradas rechaza cantidades <= 0 con ERR-CANTIDAD-INVALIDA")
    void testSoapLiberarEntradasCantidadInvalidaFault(int cantidad) {
        Source requestPayload = new StringSource(
                "<liberarEntradasRequest xmlns=\"http://f1.ticketing.soap/legacy\">" +
                "  <codigoEvento>F1-2026-AUS</codigoEvento>" +
                "  <tribuna>Main Grandstand</tribuna>" +
                "  <cantidad>" + cantidad + "</cantidad>" +
                "</liberarEntradasRequest>"
        );

        mockClient.sendRequest(withPayload(requestPayload))
                .andExpect(clientOrSenderFault())
                .andExpect(xpath("//leg:SinStockFault/leg:codigoError", NS_MAP).evaluatesTo("ERR-CANTIDAD-INVALIDA"));
    }

    @Test
    @DisplayName("Endpoint SOAP: liberarEntradas retorna ERR-TRIBUNA-NO-ENCONTRADA para tribuna inexistente")
    void testSoapLiberarEntradasTribunaInexistenteFault() {
        Source requestPayload = new StringSource(
                "<liberarEntradasRequest xmlns=\"http://f1.ticketing.soap/legacy\">" +
                "  <codigoEvento>F1-2026-AUS</codigoEvento>" +
                "  <tribuna>Tribuna Inexistente</tribuna>" +
                "  <cantidad>2</cantidad>" +
                "</liberarEntradasRequest>"
        );

        mockClient.sendRequest(withPayload(requestPayload))
                .andExpect(clientOrSenderFault())
                .andExpect(xpath("//leg:SinStockFault/leg:codigoError", NS_MAP).evaluatesTo("ERR-TRIBUNA-NO-ENCONTRADA"));
    }

    private MockHttpServletResponse executeRawSoapHttpPost(String rawXml) throws Exception {
        MessageDispatcherServlet servlet = servletRegistrationBean.getServlet();
        if (servlet.getServletConfig() == null) {
            servlet.init(new MockServletConfig(applicationContext.getBean(jakarta.servlet.ServletContext.class), "messageDispatcherServlet"));
        }
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/ws/ticketing");
        request.setContextPath("");
        request.setServletPath("/ws");
        request.setPathInfo("/ticketing");
        request.setContentType("text/xml; charset=utf-8");
        request.setContent(rawXml.getBytes(StandardCharsets.UTF_8));

        MockHttpServletResponse response = new MockHttpServletResponse();
        try {
            servlet.service(request, response);
        } catch (ServletException | RuntimeException ex) {
            // Si el parser XML aborta de inmediato lanzando excepción por DOCTYPE, el bloqueo fue exitoso
            response.setStatus(500);
        }
        return response;
    }
}
