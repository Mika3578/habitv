# Console fat JAR image (headless). Local/CI build only; no registry publish.
# Ships configuration.xml beside the JAR so DirUtils local mode uses /app
# (including /app/plugins). Mount host plugins with:
#   docker run --rm -v "$PWD/plugins:/app/plugins" habitv-console -lp

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY . .
RUN mvn -B -ntp -DskipTests -pl application/consoleView -am package \
	&& JAR="$(ls application/consoleView/target/consoleView-*-all.jar | head -n 1)" \
	&& test -n "$JAR" \
	&& cp "$JAR" /tmp/habitv.jar

# CI exports a real plugin to exercise the documented directory mount.
FROM build AS plugin-build
RUN mvn -B -ntp -DskipTests -pl plugins/curl -am package

FROM scratch AS smoke-plugin
COPY --from=plugin-build /src/plugins/curl/target/curl-*.jar /

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN mkdir -p /app/plugins /app/downloads
COPY --from=build /tmp/habitv.jar /app/habitv.jar
COPY docker/console/configuration.xml /app/configuration.xml
ENTRYPOINT ["java", "-Dhabitv.update.enabled=false", "-jar", "/app/habitv.jar"]
CMD ["-lp"]
