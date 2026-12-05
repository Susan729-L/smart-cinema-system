FROM maven:3.9.16-eclipse-temurin-17 AS maven-builder
WORKDIR /src

FROM maven-builder AS build-member2
COPY backend/member2/ ./member2/
RUN mvn -B -ntp -f member2/pom.xml -DskipTests clean install

FROM build-member2 AS build-member3
COPY backend/member3/ ./member3/
RUN mvn -B -ntp -f member3/pom.xml -Pmember2-compat \
    -pl cinema-schedule-service,cinema-coordinator -am -DskipTests clean package

FROM build-member2 AS build-member4
COPY backend/member4/order-service/ ./member4/
RUN mvn -B -ntp -f member4/pom.xml -Pmember2,middleware -DskipTests clean package

FROM maven-builder AS build-member5
COPY backend/member5/ ./member5/
RUN mvn -B -ntp -f member5/pom.xml -pl checkin-service -am -DskipTests clean package

FROM eclipse-temurin:17-jre-jammy AS runtime
RUN command -v curl >/dev/null \
    && groupadd --gid 10001 cinema \
    && useradd --uid 10001 --gid cinema --create-home cinema
WORKDIR /app
USER 10001:10001
ENTRYPOINT ["java", "-jar", "/app/service.jar"]

FROM runtime AS auth-service
COPY --from=build-member2 /src/member2/auth-service/target/auth-service-1.2.0.jar ./service.jar

FROM runtime AS schedule-service
COPY --from=build-member3 /src/member3/cinema-schedule-service/target/cinema-schedule-service-0.1.0-SNAPSHOT.jar ./service.jar

FROM runtime AS order-service
COPY --from=build-member4 /src/member4/target/order-service.jar ./service.jar

FROM runtime AS coordinator
COPY --from=build-member3 /src/member3/cinema-coordinator/target/cinema-coordinator-0.1.0-SNAPSHOT.jar ./service.jar

FROM runtime AS checkin-service
COPY --from=build-member5 /src/member5/checkin-service/target/checkin-service-1.0.0.jar ./service.jar

FROM runtime AS sentinel-dashboard
ADD --chmod=0444 https://github.com/alibaba/Sentinel/releases/download/1.8.8/sentinel-dashboard-1.8.8.jar /app/service.jar
ENTRYPOINT ["sh", "-c", "exec java -Xms64m -Xmx192m -Dserver.port=8858 -Dsentinel.dashboard.auth.username=$SENTINEL_USERNAME -Dsentinel.dashboard.auth.password=$SENTINEL_PASSWORD -jar /app/service.jar"]

FROM node:22-bookworm-slim AS build-frontend
WORKDIR /src/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
RUN npm run build:h5

FROM nginx:1.28-alpine AS gateway
COPY deploy/nginx/default.conf /etc/nginx/conf.d/default.conf
COPY --from=build-frontend /src/frontend/unpackage/dist/build/h5/ /usr/share/nginx/html/
