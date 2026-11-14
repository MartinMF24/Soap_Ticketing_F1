# Etapa 1: Build del proyecto
FROM maven:3.9.6-eclipse-temurin-17 AS build
WORKDIR /app

# Copiar descriptor de dependencias
COPY pom.xml .

# Descargar dependencias para aprovechar caché de Docker
RUN mvn dependency:go-offline -B

# Copiar código fuente y compilar
COPY src ./src
RUN mvn clean package -DskipTests

# Etapa 2: Imagen final de ejecución (Alpine JRE ligera con usuario sin privilegios)
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

# Crear grupo y usuario sin privilegios (non-root)
RUN addgroup -S appgroup && adduser -S appuser -G appgroup

# Copiar el archivo JAR generado y asignar permisos al usuario sin privilegios
COPY --from=build --chown=appuser:appgroup /app/target/f1-ticketing-legacy-soap-*.jar app.jar

USER appuser

# Configuración de puerto por defecto
ENV PORT=8080
EXPOSE 8080

# Ejecución de la aplicación
ENTRYPOINT ["java", "-Djava.security.egd=file:/dev/./urandom", "-jar", "app.jar"]
