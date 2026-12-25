# Uma receita para os três módulos: docker build --build-arg MODULO=banco .
FROM maven:3.9-eclipse-temurin-25-alpine@sha256:781f1da87cd3d142e66e47cc149c4582a652fb7f574648206d1e956170c0dc90 AS construcao
ARG MODULO
WORKDIR /codigo
COPY pom.xml .
COPY banco/pom.xml banco/
COPY carga/pom.xml carga/
COPY operador/pom.xml operador/
COPY ${MODULO}/src ${MODULO}/src
RUN --mount=type=cache,target=/root/.m2,sharing=private mvn -B -q -pl ${MODULO} -DskipTests package \
 && mkdir -p /saida/lib \
 && cp ${MODULO}/target/app.jar /saida/ \
 && if [ -d ${MODULO}/target/lib ]; then cp ${MODULO}/target/lib/*.jar /saida/lib/; fi

FROM eclipse-temurin:25-jre-alpine@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89
# O tini fica como processo 1. Sem ele o Java seria o processo 1, e o Linux
# não deixa um processo 1 ser morto de dentro do próprio contêiner.
RUN apk upgrade --no-cache && apk add --no-cache tini && adduser -D -u 10001 app
WORKDIR /app
COPY --from=construcao /saida/ ./
USER 10001
ENTRYPOINT ["/sbin/tini", "--", "java", "-XX:MaxRAMPercentage=70", "-XX:+ExitOnOutOfMemoryError", "-jar", "app.jar"]
