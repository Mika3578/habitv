# Console fat JAR image (headless). Local/CI build only; no registry publish.
# Build: docker build -t habitv-console .
# Run:   docker run --rm -v "$PWD/plugins:/app/plugins" habitv-console -lp

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY . .
RUN mvn -B -ntp -DskipTests -pl application/consoleView -am package \
	&& JAR="$(ls application/consoleView/target/consoleView-*-all.jar | head -n 1)" \
	&& test -n "$JAR" \
	&& cp "$JAR" /tmp/habitv.jar

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN mkdir -p /app/plugins
COPY --from=build /tmp/habitv.jar /app/habitv.jar
ENTRYPOINT ["java", "-jar", "/app/habitv.jar"]
CMD ["-lp"]
