FROM maven:3.9.16-eclipse-temurin-17 AS maven-builder
WORKDIR /src

FROM maven-builder AS build-member2
COPY backend/member2/ ./member2/
RUN mvn -B -ntp -f member2/pom.xml -DskipTests clean install

FROM build-member2 AS build-member3
COPY backend/member3/ ./member3/
RUN mvn -B -ntp -f member3/pom.xml -Pmember2-compat \
    -pl cinema-schedule-service -am -DskipTests clean package

FROM maven-builder AS build-member5
COPY backend/member5/ ./member5/
RUN mvn -B -ntp -f member5/pom.xml -pl checkin-service -am -DskipTests clean package

FROM eclipse-temurin:17-jre-jammy AS runtime
RUN command -v curl >/dev/null \
    && groupadd --gid 10001 cinema \
    && useradd --uid 10001 --gid cinema --no-create-home cinema
WORKDIR /app
USER 10001:10001
ENTRYPOINT ["java", "-jar", "/app/service.jar"]

FROM runtime AS auth-service
COPY --from=build-member2 /src/member2/auth-service/target/auth-service-1.2.0.jar ./service.jar

FROM runtime AS schedule-service
COPY --from=build-member3 /src/member3/cinema-schedule-service/target/cinema-schedule-service-0.1.0-SNAPSHOT.jar ./service.jar

FROM runtime AS checkin-service
COPY --from=build-member5 /src/member5/checkin-service/target/checkin-service-1.0.0.jar ./service.jar
