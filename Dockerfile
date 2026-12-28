FROM node:24-alpine AS web
WORKDIR /web
COPY frontend/package*.json ./
RUN npm install --no-audit --no-fund
COPY frontend/ ./
RUN sed -i "s#apiUrl: '[^']*'#apiUrl: ''#" src/environments/environment*.ts && npm run build:prod

FROM maven:3.9-eclipse-temurin-21 AS api
WORKDIR /src
COPY backend/pom.xml ./
RUN mvn -q -B dependency:go-offline
COPY backend/src ./src
COPY --from=web /web/dist/frontend/browser ./src/main/resources/static
RUN mvn -q -B package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=api /src/target/campa-tpme.war app.war
ENV LOG_DIR=/app/data/logs UPLOAD_DIR=/app/data/uploads
CMD ["java","-XX:MaxRAMPercentage=75","-jar","app.war"]
