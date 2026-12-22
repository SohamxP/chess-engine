# One public origin for the frontend and the Java engine; no CORS configuration.
# Default builds web-vue/ (Vue 3 + Frappe UI). To roll back to React:
#   docker build --build-arg FRONTEND_DIR=web -t plysense:rollback .
FROM node:22-alpine AS frontend
ARG FRONTEND_DIR=web-vue
WORKDIR /build
COPY docs/benchmarks/ ./docs/benchmarks/
COPY ${FRONTEND_DIR}/package*.json ./${FRONTEND_DIR}/
WORKDIR /build/${FRONTEND_DIR}
RUN if [ "${FRONTEND_DIR}" = "web-vue" ]; then npm ci --no-audit --no-fund; else npm install --no-audit --no-fund; fi
COPY ${FRONTEND_DIR}/ ./
RUN npm run build

FROM maven:3.9-eclipse-temurin-25 AS backend
ARG FRONTEND_DIR=web-vue
WORKDIR /build
COPY pom.xml ./
RUN mvn --batch-mode -q dependency:go-offline
COPY src/ ./src/
COPY --from=frontend /build/${FRONTEND_DIR}/dist/ ./src/main/resources/static/
RUN mvn --batch-mode -q -DskipTests package

FROM eclipse-temurin:25-jre-noble
WORKDIR /app
COPY --from=backend /build/target/chess-engine-1.0.0.jar ./chess-engine.jar
ENV PORT=10000
EXPOSE 10000
# Keep heap below the Render Free 512 MiB limit; use spring port config.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=60.0", "-jar", "/app/chess-engine.jar"]
