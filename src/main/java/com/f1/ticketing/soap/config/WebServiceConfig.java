package com.f1.ticketing.soap.config;

import com.f1.ticketing.soap.exception.SinStockException;
import com.f1.ticketing.soap.exception.SinStockFault;
import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.bind.Marshaller;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.io.ClassPathResource;
import org.springframework.ws.config.annotation.EnableWs;
import org.springframework.ws.config.annotation.WsConfigurer;
import org.springframework.ws.server.EndpointInterceptor;
import org.springframework.ws.server.endpoint.adapter.method.MethodArgumentResolver;
import org.springframework.ws.server.endpoint.adapter.method.MethodReturnValueHandler;
import org.springframework.ws.soap.SoapFault;
import org.springframework.ws.soap.SoapFaultDetail;
import org.springframework.ws.soap.SoapMessageCreationException;
import org.springframework.ws.soap.saaj.SaajSoapMessage;
import org.springframework.ws.soap.saaj.SaajSoapMessageFactory;
import org.springframework.ws.soap.server.endpoint.SoapFaultAnnotationExceptionResolver;
import org.springframework.ws.soap.server.endpoint.SoapFaultDefinition;
import org.springframework.ws.soap.server.endpoint.SoapFaultMappingExceptionResolver;
import org.springframework.ws.soap.server.endpoint.interceptor.PayloadValidatingInterceptor;
import org.springframework.ws.transport.http.MessageDispatcherServlet;
import org.springframework.ws.wsdl.wsdl11.DefaultWsdl11Definition;
import org.springframework.xml.xsd.SimpleXsdSchema;
import org.springframework.xml.xsd.XsdSchema;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

@EnableWs
@Configuration
public class WebServiceConfig implements WsConfigurer {

    private static final Logger log = LoggerFactory.getLogger(WebServiceConfig.class);

    /**
     * Registra el interceptor de validación de esquema XSD para rechazar payloads
     * malformados, elementos no definidos o tipos de datos inválidos antes de llegar al endpoint.
     */
    @Override
    public void addInterceptors(List<EndpointInterceptor> interceptors) {
        PayloadValidatingInterceptor validatingInterceptor = new PayloadValidatingInterceptor();
        validatingInterceptor.setValidateRequest(true);
        validatingInterceptor.setValidateResponse(true);
        validatingInterceptor.setXsdSchema(ticketingSchema());
        interceptors.add(validatingInterceptor);
    }

    @Override
    public void addArgumentResolvers(List<MethodArgumentResolver> argumentResolvers) {
        // Sin resolvedores de argumentos personalizados adicionales
    }

    @Override
    public void addReturnValueHandlers(List<MethodReturnValueHandler> returnValueHandlers) {
        // Sin manejadores de valor de retorno personalizados adicionales
    }

    /**
     * Resuelve excepciones anotadas con @SoapFault (como SinStockException) e inyecta
     * el detalle estructurado SinStockFault (mensaje y codigoError) en el nodo <detail> del SOAP Fault.
     */
    @Bean
    public SoapFaultAnnotationExceptionResolver sinStockSoapFaultAnnotationExceptionResolver() {
        SoapFaultAnnotationExceptionResolver resolver = new SoapFaultAnnotationExceptionResolver() {
            private final JAXBContext jaxbContext;

            {
                try {
                    this.jaxbContext = JAXBContext.newInstance(SinStockFault.class);
                } catch (JAXBException e) {
                    throw new IllegalStateException("No se pudo inicializar JAXBContext para SinStockFault", e);
                }
            }

            @Override
            protected void customizeFault(Object endpoint, Exception ex, SoapFault fault) {
                if (ex instanceof SinStockException sinStockEx && sinStockEx.getFaultInfo() != null) {
                    try {
                        SoapFaultDetail detail = fault.addFaultDetail();
                        Marshaller marshaller = jaxbContext.createMarshaller();
                        marshaller.setProperty(Marshaller.JAXB_FRAGMENT, Boolean.TRUE);
                        marshaller.marshal(sinStockEx.getFaultInfo(), detail.getResult());
                    } catch (JAXBException e) {
                        log.error("Error al serializar el detalle SinStockFault en el SOAP Fault", e);
                    }
                }
            }
        };
        resolver.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return resolver;
    }

    /**
     * Escudo de excepciones genéricas para evitar filtración de información sensible
     * o detalles de infraestructura en caso de errores inesperados.
     */
    @Bean
    public SoapFaultMappingExceptionResolver fallbackExceptionResolver() {
        SoapFaultMappingExceptionResolver exceptionResolver = new SoapFaultMappingExceptionResolver();
        SoapFaultDefinition faultDefinition = new SoapFaultDefinition();
        faultDefinition.setFaultCode(SoapFaultDefinition.SERVER);
        faultDefinition.setFaultStringOrReason("Error interno procesando la solicitud SOAP");
        exceptionResolver.setDefaultFault(faultDefinition);
        exceptionResolver.setOrder(1);
        return exceptionResolver;
    }

    /**
     * Configuración del MessageDispatcherServlet de Spring-WS para enrutar
     * las peticiones SOAP a través de la ruta base '/ws/*'.
     */
    @Bean
    public ServletRegistrationBean<MessageDispatcherServlet> messageDispatcherServlet(ApplicationContext applicationContext) {
        MessageDispatcherServlet servlet = new MessageDispatcherServlet();
        servlet.setApplicationContext(applicationContext);
        servlet.setTransformWsdlLocations(true);
        return new ServletRegistrationBean<>(servlet, "/ws/*");
    }

    /**
     * Expone el contrato WSDL generado automáticamente en /ws/ticketing.wsdl
     * y mapea el endpoint a /ws/ticketing.
     */
    @Bean(name = "ticketing")
    public DefaultWsdl11Definition defaultWsdl11Definition(XsdSchema ticketingSchema) {
        DefaultWsdl11Definition wsdl11Definition = new DefaultWsdl11Definition();
        wsdl11Definition.setPortTypeName("F1TicketingSoapPort");
        wsdl11Definition.setLocationUri("/ws/ticketing");
        wsdl11Definition.setTargetNamespace("http://f1.ticketing.soap/legacy");
        wsdl11Definition.setSchema(ticketingSchema);
        return wsdl11Definition;
    }

    /**
     * Fábrica de mensajes SOAP SAAJ endurecida contra ataques XXE y XML Bomb:
     * deshabilita la resolución de DTDs externos vía JAXP y rechaza explícitamente
     * declaraciones DOCTYPE o ENTITY antes de que SAAJ invoque al parser XML.
     */
    @Bean
    public SaajSoapMessageFactory messageFactory() {
        System.setProperty("javax.xml.accessExternalDTD", "");
        System.setProperty("javax.xml.accessExternalSchema", "");

        return new SaajSoapMessageFactory() {
            @Override
            public SaajSoapMessage createWebServiceMessage(InputStream inputStream) throws IOException {
                byte[] payloadBytes = inputStream.readAllBytes();
                String normalizedPayload = new String(payloadBytes, StandardCharsets.UTF_8)
                        .toLowerCase(Locale.ROOT);
                if (normalizedPayload.contains("<!doctype") || normalizedPayload.contains("<!entity")) {
                    log.warn("Payload SOAP rechazado por contener declaración XML prohibida (DOCTYPE/ENTITY)");
                    throw new SoapMessageCreationException(
                            "Declaraciones XML DOCTYPE/ENTITY no permitidas por política anti-XXE");
                }
                return super.createWebServiceMessage(new ByteArrayInputStream(payloadBytes));
            }
        };
    }

    /**
     * Carga el esquema XSD con las definiciones de tipos, operaciones y fallos.
     */
    @Bean
    public XsdSchema ticketingSchema() {
        return new SimpleXsdSchema(new ClassPathResource("xsd/ticketing.xsd"));
    }
}
