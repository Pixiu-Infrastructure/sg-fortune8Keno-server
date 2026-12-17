# ---- Stage 1: Build ----
# Base images are pinned by digest, so the same commit always builds on the same JDK and JRE.
# To move to newer patch releases: bash tools/pin-base-images.sh, then rebuild and rerun the tests.
# The build stage runs on the build machine's own platform (the jar is the same on any platform);
# only the runtime image is linux/amd64.
FROM --platform=$BUILDPLATFORM maven:3.9-eclipse-temurin-17@sha256:1a352420f7aba21f5ad08df31bab55f74c013fb491f1ae8ab1dd7ff9ed698584 AS build

WORKDIR /app

# pom.xml first: the dependency layer stays cached until pom.xml changes.
COPY pom.xml .
RUN mvn -B dependency:go-offline

# Tests run here, so the jar in the image is the one that passed them.
COPY src ./src
RUN mvn -B clean verify

# ---- Stage 2: Runtime ----
# JRE only: no Maven, no source code, no build tooling.
FROM eclipse-temurin:17-jre-alpine@sha256:2b4113ae80e31f103b284dd3bc3e008add670cf8555417b5b289fa1128f2f0a3

WORKDIR /app

COPY --from=build /app/target/*.jar app.jar

# Build flags and identity, written to /app/build.json and returned on GET /fortune8Keno/version.
#   RIGGING        disabled (default): production build, force tools off.
#                  enabled: integration / dev build, force tools switched on at run time with
#                  ALLOW_RIGGING=1. A RIGGING=disabled image refuses to start with ALLOW_RIGGING=1.
#   BUILD_VERSION  image version from CI (tag v1.2.3 -> 1.2.3, branch -> 1.0.<run>).
#   GIT_COMMIT     commit the image was built from.
#   jarSha256      SHA-256 of app.jar, computed here.
ARG RIGGING=disabled
ARG BUILD_VERSION=local
ARG GIT_COMMIT=unknown
RUN case "$RIGGING" in \
      enabled) FLAG=true ;; \
      disabled) FLAG=false ;; \
      *) echo "RIGGING must be enabled or disabled, got '$RIGGING'" >&2; exit 1 ;; \
    esac; \
    printf '{"rigging": %s, "version": "%s", "commit": "%s", "jarSha256": "%s"}\n' \
      "$FLAG" "$BUILD_VERSION" "$GIT_COMMIT" "$(sha256sum app.jar | cut -d' ' -f1)" > /app/build.json; \
    cat /app/build.json

# Run as an unprivileged user. app.jar and build.json stay owned by root: readable, not writable.
RUN addgroup -S app && adduser -S -D -H -u 10001 -G app app
USER app

EXPOSE 8080

# Liveness for Docker / orchestrators (busybox wget is part of the alpine base).
HEALTHCHECK --interval=15s --timeout=3s --start-period=30s --retries=3 \
  CMD wget -q -O /dev/null http://127.0.0.1:8080/keno-pixiugame/fortune8Keno/health || exit 1

ENTRYPOINT ["java", "-jar", "app.jar"]
