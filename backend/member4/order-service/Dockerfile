# 多阶段构建：先构建（Maven 缓存依赖层），再生成运行镜像
# 成员6 部署说明见 deploy/DEPLOY.md；此处只负责镜像构建与健康检查
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml .
# 预拉依赖（利用 Docker 层缓存）
RUN mvn -q -B dependency:go-offline || true
COPY src ./src
# 默认不带 member2 profile（无需成员2构件）；如团队已统一安装构件，可加 -Pmember2
RUN mvn -q -B -DskipTests package

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /build/target/order-service.jar app.jar
EXPOSE 8080
# 探针由 K8s 配置（deploy/k8s/order-service.yaml）：
# readinessProbe: GET /actuator/health/readiness
# livenessProbe:  GET /actuator/health/liveness
ENTRYPOINT ["java", "-jar", "app.jar"]
