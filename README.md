# F1 Ticketing Legacy SOAP Service (`f1-ticketing-legacy-soap`)

Microservicio backend independiente desarrollado en **Java 17 / Spring Boot 3.3**, diseñado para simular el **proveedor oficial de entradas de la Fórmula 1**. Al concebirse como un sistema corporativo de naturaleza **Legacy**, toda la comunicación hacia el exterior se realiza de forma estricta mediante el protocolo **XML/SOAP 1.1**.

---

## 1. La Idea del Sistema

En las arquitecturas empresariales modernas es habitual convivir con sistemas centrales existentes (*legacy providers*). Este proyecto recrea dicho escenario:
* **Rol:** Proveedor central de inventario y reservas de localidades para las carreras oficiales de la Fórmula 1 (temporadas 2026/2027).
* **Protocolo Estricto:** No expone endpoints REST/JSON. Toda comunicación exige sobres **SOAP Envelope** validados mediante un contrato formal **WSDL 1.1**, esquemas **XSD** y `PayloadValidatingInterceptor`.
* **Persistencia Integrada:** Utiliza una base de datos relacional en memoria (H2) precargada con información masiva y fidedigna de las 19 carreras y 76 tribunas del calendario oficial.
* **Transaccionalidad Atómica y Concurrencia Segura:** Garantiza que las compras decrementen el stock en tiempo real de forma atómica y aislada bajo alta concurrencia mediante bloqueo pesimista (`PESSIMISTIC_WRITE`).

---

## 2. Cómo Funciona Internamente

El sistema opera bajo un flujo de procesamiento por capas altamente desacopladas y endurecidas:

```mermaid
sequenceDiagram
    autonumber
    actor Cliente as Cliente SOAP (Local / Render)
    participant Servlet as MessageDispatcherServlet
    participant Validator as PayloadValidatingInterceptor (XSD)
    participant Endpoint as F1TicketingEndpoint
    participant Service as F1TicketingSoapServiceImpl
    participant Repo as InventarioGradaRepository
    participant DB as H2 Database (Memoria)

    Cliente->>Servlet: POST /ws/ticketing (SOAP Envelope XML)
    Servlet->>Validator: Valida estructura y tipos contra ticketing.xsd
    Validator->>Endpoint: Enruta según QName (@PayloadRoot)
    
    alt Operación: consultarDisponibilidad
        Endpoint->>Service: consultarDisponibilidad(codigoEvento)
        Service->>Repo: findByCodigoEvento(codigoEvento)
        Repo->>DB: SELECT * FROM inventario_grada WHERE codigo_evento = ?
        DB-->>Repo: Listado de tribunas, precios y stock
        Repo-->>Service: Entidades InventarioGrada
        Service-->>Endpoint: List<InventarioGrada>
        Endpoint-->>Servlet: ConsultarDisponibilidadResponse (XML)
        Servlet-->>Cliente: HTTP 200 OK + SOAP Response
    else Operación: reservarEntradas
        Endpoint->>Service: reservarEntradas(codigoEvento, tribuna, cantidad)
        Service->>Repo: findByCodigoEventoAndTribunaForUpdate(codigoEvento, tribuna)
        Repo->>DB: SELECT ... FOR UPDATE (PESSIMISTIC_WRITE)
        DB-->>Repo: Entidad bloqueada para actualización
        
        alt Stock suficiente (stock >= cantidad)
            Note over Service: Resta stock (stock - cantidad)<br/>Genera código seguro "TKT-XXXXX" (SecureRandom)
            Service->>Repo: save(grada) [@Transactional]
            Repo->>DB: UPDATE inventario_grada SET stock = ?
            Service-->>Endpoint: Código confirmación (ej. TKT-39182)
            Endpoint-->>Servlet: ReservarEntradasResponse (XML)
            Servlet-->>Cliente: HTTP 200 OK + SOAP Response
        else Error de negocio / Stock insuficiente
            Note over Service: Lanza SinStockException (@SoapFault + SinStockFault)
            Service-->>Endpoint: Exception SinStockException
            Endpoint-->>Servlet: Mapeo de Excepción a SOAP Fault + <detail><SinStockFault>
            Servlet-->>Cliente: HTTP 500 + SOAP-ENV:Fault (Client)
        end
    end
```

### Flujos y Controles de Seguridad Clave:
1. **Carga Inicial Masiva:** Al arrancar la aplicación, Spring Boot ejecuta automáticamente `src/main/resources/data.sql`, poblando la base de datos relacional H2 con **76 tribunas** pertenecientes a **19 Grandes Premios**.
2. **Validación Estricta de Contrato XSD y Protección XML:** Todas las peticiones y respuestas SOAP son validadas contra `ticketing.xsd` mediante `PayloadValidatingInterceptor`, rechazando elementos no reconocidos, tipos inválidos y previniendo ataques XXE / expansión de entidades (`DOCTYPE`).
3. **Reserva Transaccional con Bloqueo Pesimista:** Adquiere un bloqueo de escritura (`LockModeType.PESSIMISTIC_WRITE`) sobre la fila del inventario para evitar condiciones de carrera (*race conditions / overselling*) ante peticiones simultáneas, y genera códigos de confirmación mediante `SecureRandom`.
4. **Sanitización y Manejo Estandarizado de Fallos:** Los logs están protegidos contra *Log Injection (CRLF)* y los errores de negocio devuelven un **SOAP Fault** (`SOAP-ENV:Client`) incluyendo el nodo `<detail><SinStockFault>` con códigos de error catalogados (`ERR-STOCK-INSUFICIENTE`, `ERR-TRIBUNA-NO-ENCONTRADA`, `ERR-CANTIDAD-INVALIDA`, `ERR-DATOS-INCOMPLETOS`, `ERR-DATOS-INVALIDOS`).

---

## 3. Patrones de Diseño y Arquitectura Utilizados

| Patrón de Diseño | Componente / Implementación | Propósito |
| :--- | :--- | :--- |
| **Front Controller Pattern** | `MessageDispatcherServlet` | Intercepta de forma centralizada todas las peticiones dirigidas a `/ws/*`, gestionando el ciclo de vida del mensaje SOAP y la publicación dinámica del WSDL. |
| **Intercepting Filter Pattern** | `PayloadValidatingInterceptor` (`WsConfigurer`) | Valida las cargas útiles XML de entrada y salida contra `ticketing.xsd` antes de invocar la lógica de negocio. |
| **Endpoint / Controller Pattern** | `F1TicketingEndpoint` (`@Endpoint`, `@PayloadRoot`) | Desacopla el transporte HTTP de la lógica de enrutamiento; procesa el mensaje inspeccionando el elemento raíz XML (`QName`) y el namespace `http://f1.ticketing.soap/legacy`. |
| **Service Layer Pattern** | `F1TicketingSoapService` & `F1TicketingSoapServiceImpl` | Encapsula la lógica de negocio, la sanitización de logs y las reglas de validación de entradas. |
| **Repository Pattern** | `InventarioGradaRepository` (`JpaRepository`) | Abstrae el acceso a datos mediante consultas parametrizadas JPQL seguras contra SQL Injection. |
| **Data Transfer Object (DTO)** | Paquete `dto.*` (`ConsultarDisponibilidadRequest`, etc.) | Objetos estructurados y anotados con JAXB (`@XmlRootElement`, `@XmlElement`) que definen el contrato XML de entrada y salida. |
| **Adapter Pattern** | `LocalDateAdapter` (`XmlAdapter<String, LocalDate>`) | Transforma bidireccionalmente `java.time.LocalDate` al formato ISO-8601 (`YYYY-MM-DD` / `xs:date`). |
| **Pessimistic Offline Lock & ACID** | `@Transactional` + `@Lock(LockModeType.PESSIMISTIC_WRITE)` | Asegura que la consulta, validación y descuento de stock se ejecuten de manera serializada sobre la grada, evitando sobreventa bajo concurrencia. |
| **Exception Shielding / Fault Mapping** | `SinStockException` + `SoapFaultAnnotationExceptionResolver` | Transforma excepciones de negocio en un sobre `<SOAP-ENV:Fault>` con detalle `<SinStockFault>` y oculta errores internos de infraestructura. |

---

## 4. Endpoints y Entornos de Ejecución

| Recurso | Entorno Local | Entorno en la Nube (Render) |
| :--- | :--- | :--- |
| **Contrato WSDL 1.1** | `http://localhost:8080/ws/ticketing.wsdl` | `https://<tu-app>.onrender.com/ws/ticketing.wsdl` |
| **Endpoint SOAP (POST)** | `http://localhost:8080/ws/ticketing` | `https://<tu-app>.onrender.com/ws/ticketing` |
| **Consola H2 Web** | *Deshabilitada por defecto (`H2_CONSOLE_ENABLED=false`)* | *Deshabilitada por seguridad* |

---

## 5. Guía de Consumo de los Endpoints

Todas las peticiones deben enviarse mediante **HTTP POST** con la cabecera:
```http
Content-Type: text/xml; charset=utf-8
```

### Operación 1: Consultar Disponibilidad (`consultarDisponibilidadRequest`)

```xml
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                  xmlns:leg="http://f1.ticketing.soap/legacy">
   <soapenv:Header/>
   <soapenv:Body>
      <leg:consultarDisponibilidadRequest>
         <leg:codigoEvento>F1-2026-MAD</leg:codigoEvento>
      </leg:consultarDisponibilidadRequest>
   </soapenv:Body>
</soapenv:Envelope>
```

### Operación 2: Reservar Entradas (`reservarEntradasRequest`)

```xml
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/"
                  xmlns:leg="http://f1.ticketing.soap/legacy">
   <soapenv:Header/>
   <soapenv:Body>
      <leg:reservarEntradasRequest>
         <leg:codigoEvento>F1-2026-MAD</leg:codigoEvento>
         <leg:tribuna>Paddock Club Madrid</leg:tribuna>
         <leg:cantidad>2</leg:cantidad>
      </leg:reservarEntradasRequest>
   </soapenv:Body>
</soapenv:Envelope>
```

#### Respuesta de Error Estructurada (SOAP Fault):
```xml
<SOAP-ENV:Envelope xmlns:SOAP-ENV="http://schemas.xmlsoap.org/soap/envelope/">
   <SOAP-ENV:Header/>
   <SOAP-ENV:Body>
      <SOAP-ENV:Fault>
         <faultcode>SOAP-ENV:Client</faultcode>
         <faultstring xml:lang="en">Stock insuficiente para la tribuna 'Paddock Club Madrid' en el evento 'F1-2026-MAD'. Stock disponible: 500, cantidad solicitada: 999999.</faultstring>
         <detail>
            <ns2:SinStockFault xmlns:ns2="http://f1.ticketing.soap/legacy">
               <mensaje>Stock insuficiente para la tribuna 'Paddock Club Madrid' en el evento 'F1-2026-MAD'. Stock disponible: 500, cantidad solicitada: 999999.</mensaje>
               <codigoError>ERR-STOCK-INSUFICIENTE</codigoError>
            </ns2:SinStockFault>
         </detail>
      </SOAP-ENV:Fault>
   </SOAP-ENV:Body>
</SOAP-ENV:Envelope>
```

---

## 6. Ejecución Local Rápida

```powershell
# Ejecutar suite completa de pruebas (unitarias, concurrencia, integración SOAP y seguridad):
.\mvnw.cmd clean test

# Iniciar el servidor localmente en el puerto 8080:
.\mvnw.cmd spring-boot:run
```
