package com.f1.ticketing.soap;

import com.f1.ticketing.soap.model.InventarioGrada;
import com.f1.ticketing.soap.repository.InventarioGradaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.ApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.ws.test.server.MockWebServiceClient;
import org.springframework.ws.wsdl.wsdl11.DefaultWsdl11Definition;
import org.springframework.xml.transform.StringSource;

import javax.xml.XMLConstants;
import javax.xml.transform.Source;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import javax.xml.validation.Validator;
import java.io.StringWriter;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.ws.test.server.RequestCreators.withPayload;
import static org.springframework.ws.test.server.ResponseMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:f1_contract_db;DB_CLOSE_DELAY=-1")
class TicketingContractTest {

    private static final String NAMESPACE = "http://f1.ticketing.soap/legacy";
    private static final Map<String, String> NS_MAP = Map.of("leg", NAMESPACE);
    private static final ClassPathResource XSD_RESOURCE = new ClassPathResource("xsd/ticketing.xsd");

    @Autowired
    private ApplicationContext applicationContext;

    @SpyBean
    private InventarioGradaRepository repository;

    private MockWebServiceClient mockClient;

    @BeforeEach
    void setUp() {
        reset(repository);
        mockClient = MockWebServiceClient.createClient(applicationContext);
    }

    @Test
    @DisplayName("Contrato WSDL: debe exponer consultarDisponibilidad, reservarEntradas, liberarEntradas y SinStockFault")
    void testWsdlContainsAllOperationsAndFault() throws Exception {
        DefaultWsdl11Definition wsdl = applicationContext.getBean("ticketing", DefaultWsdl11Definition.class);
        assertNotNull(wsdl, "El bean DefaultWsdl11Definition 'ticketing' debe existir");

        Source wsdlSource = wsdl.getSource();
        assertNotNull(wsdlSource, "El WSDL generado no debe ser nulo");

        TransformerFactory transformerFactory = TransformerFactory.newInstance();
        transformerFactory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        Transformer transformer = transformerFactory.newTransformer();
        StringWriter writer = new StringWriter();
        transformer.transform(wsdlSource, new StreamResult(writer));
        String wsdlXml = writer.toString();

        assertTrue(wsdlXml.contains("consultarDisponibilidad"), "WSDL debe contener la operación consultarDisponibilidad");
        assertTrue(wsdlXml.contains("reservarEntradas"), "WSDL debe contener la operación reservarEntradas");
        assertTrue(wsdlXml.contains("liberarEntradas"), "WSDL debe contener la operación liberarEntradas");
        assertTrue(wsdlXml.contains("SinStockFault"), "WSDL debe contener el elemento SinStockFault");
    }

    @Test
    @DisplayName("Contrato XSD: consultarDisponibilidadRequest retorna payload válido contra ticketing.xsd")
    void testConsultarDisponibilidadValidAgainstXsd() throws Exception {
        Source requestPayload = new StringSource(
                "<consultarDisponibilidadRequest xmlns=\"http://f1.ticketing.soap/legacy\">" +
                "  <codigoEvento>F1-2026-MAD</codigoEvento>" +
                "</consultarDisponibilidadRequest>"
        );

        mockClient.sendRequest(withPayload(requestPayload))
                .andExpect(noFault())
                .andExpect(validPayload(XSD_RESOURCE))
                .andExpect(xpath("//leg:gradas", NS_MAP).exists());
    }

    @Test
    @DisplayName("Contrato XSD: reservarEntradasRequest exitoso retorna payload válido contra ticketing.xsd")
    void testReservarEntradasValidAgainstXsd() throws Exception {
        String codigoEvento = "F1-2026-QAT";
        String tribuna = "Main Grandstand";
        InventarioGrada antes = repository.findByCodigoEventoAndTribunaIgnoreCase(codigoEvento, tribuna).orElseThrow();
        int stockOriginal = antes.getStock();

        try {
            Source requestPayload = new StringSource(
                    "<reservarEntradasRequest xmlns=\"http://f1.ticketing.soap/legacy\">" +
                    "  <codigoEvento>" + codigoEvento + "</codigoEvento>" +
                    "  <tribuna>" + tribuna + "</tribuna>" +
                    "  <cantidad>3</cantidad>" +
                    "</reservarEntradasRequest>"
            );

            mockClient.sendRequest(withPayload(requestPayload))
                    .andExpect(noFault())
                    .andExpect(validPayload(XSD_RESOURCE))
                    .andExpect(xpath("//leg:codigoConfirmacion", NS_MAP).exists());

            InventarioGrada despues = repository.findByCodigoEventoAndTribunaIgnoreCase(codigoEvento, tribuna).orElseThrow();
            assertEquals(stockOriginal - 3, despues.getStock());
        } finally {
            InventarioGrada restaurar = repository.findByCodigoEventoAndTribunaIgnoreCase(codigoEvento, tribuna).orElseThrow();
            restaurar.setStock(stockOriginal);
            repository.save(restaurar);
        }
    }

    @Test
    @DisplayName("Contrato XSD: liberarEntradasRequest exitoso retorna payload válido y stock incrementado")
    void testLiberarEntradasValidAgainstXsdAndIncrementsStock() throws Exception {
        String codigoEvento = "F1-2026-QAT";
        String tribuna = "North Grandstand";
        InventarioGrada antes = repository.findByCodigoEventoAndTribunaIgnoreCase(codigoEvento, tribuna).orElseThrow();
        int stockOriginal = antes.getStock();

        try {
            Source requestPayload = new StringSource(
                    "<liberarEntradasRequest xmlns=\"http://f1.ticketing.soap/legacy\">" +
                    "  <codigoEvento>" + codigoEvento + "</codigoEvento>" +
                    "  <tribuna>" + tribuna + "</tribuna>" +
                    "  <cantidad>4</cantidad>" +
                    "</liberarEntradasRequest>"
            );

            mockClient.sendRequest(withPayload(requestPayload))
                    .andExpect(noFault())
                    .andExpect(validPayload(XSD_RESOURCE))
                    .andExpect(xpath("//leg:codigoConfirmacion", NS_MAP).exists())
                    .andExpect(xpath("//leg:stockActualizado", NS_MAP).evaluatesTo(String.valueOf(stockOriginal + 4)));

            InventarioGrada despues = repository.findByCodigoEventoAndTribunaIgnoreCase(codigoEvento, tribuna).orElseThrow();
            assertEquals(stockOriginal + 4, despues.getStock());
        } finally {
            InventarioGrada restaurar = repository.findByCodigoEventoAndTribunaIgnoreCase(codigoEvento, tribuna).orElseThrow();
            restaurar.setStock(stockOriginal);
            repository.save(restaurar);
        }
    }

    @Test
    @DisplayName("Contrato XSD: reservarEntradasRequest sin stock retorna SOAP Fault con detalle SinStockFault válido")
    void testReservarEntradasSinStockFaultDetailValidAgainstXsd() throws Exception {
        Source requestPayload = new StringSource(
                "<reservarEntradasRequest xmlns=\"http://f1.ticketing.soap/legacy\">" +
                "  <codigoEvento>F1-2026-QAT</codigoEvento>" +
                "  <tribuna>Main Grandstand</tribuna>" +
                "  <cantidad>999999</cantidad>" +
                "</reservarEntradasRequest>"
        );

        mockClient.sendRequest(withPayload(requestPayload))
                .andExpect(clientOrSenderFault())
                .andExpect(xpath("//leg:SinStockFault/leg:codigoError", NS_MAP).evaluatesTo("ERR-STOCK-INSUFICIENTE"))
                .andExpect(xpath("//leg:SinStockFault/leg:mensaje", NS_MAP).exists())
                .andExpect((request, response) -> {
                    org.springframework.ws.soap.SoapMessage soapResponse =
                            (org.springframework.ws.soap.SoapMessage) response;
                    org.springframework.ws.soap.SoapFault fault = soapResponse.getSoapBody().getFault();
                    assertNotNull(fault, "Debe existir un SOAP Fault");
                    assertNotNull(fault.getFaultDetail(), "El SOAP Fault debe incluir <detail>");
                    org.springframework.ws.soap.SoapFaultDetailElement detailElement =
                            fault.getFaultDetail().getDetailEntries().next();
                    assertNotNull(detailElement, "El <detail> debe contener el elemento SinStockFault");

                    try {
                        SchemaFactory schemaFactory = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);
                        Schema schema = schemaFactory.newSchema(new StreamSource(XSD_RESOURCE.getInputStream()));
                        Validator validator = schema.newValidator();
                        validator.validate(detailElement.getSource());
                    } catch (Exception e) {
                        fail("El detalle SinStockFault no cumple con el esquema XSD: " + e.getMessage());
                    }
                });
    }

    @Test
    @DisplayName("Contrato SOAP Fault: error inesperado retorna SOAP-ENV:Server genérico sin filtrar stacktrace")
    void testUnexpectedRuntimeExceptionReturnsGenericServerFaultWithoutStacktrace() {
        doThrow(new RuntimeException("jdbc:h2:secret-internal-error-trace"))
                .when(repository)
                .findByCodigoEvento("F1-ERR-INTERNAL");

        Source requestPayload = new StringSource(
                "<consultarDisponibilidadRequest xmlns=\"http://f1.ticketing.soap/legacy\">" +
                "  <codigoEvento>F1-ERR-INTERNAL</codigoEvento>" +
                "</consultarDisponibilidadRequest>"
        );

        mockClient.sendRequest(withPayload(requestPayload))
                .andExpect(serverOrReceiverFault("Error interno procesando la solicitud SOAP"))
                .andExpect((request, response) -> {
                    org.springframework.ws.soap.SoapMessage soapResponse =
                            (org.springframework.ws.soap.SoapMessage) response;
                    try {
                        TransformerFactory tf = TransformerFactory.newInstance();
                        tf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
                        StringWriter sw = new StringWriter();
                        tf.newTransformer().transform(new DOMSource(soapResponse.getDocument()), new StreamResult(sw));
                        String xml = sw.toString();

                        assertFalse(xml.contains("secret-internal-error-trace"),
                                "No debe filtrarse el mensaje de la excepción interna");
                        assertFalse(xml.contains("RuntimeException"),
                                "No debe filtrarse el nombre de clase o stacktrace");
                    } catch (Exception e) {
                        fail("No se pudo serializar la respuesta SOAP Fault: " + e.getMessage());
                    }
                });
    }
}
