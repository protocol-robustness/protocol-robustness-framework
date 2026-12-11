# syntax=docker/dockerfile:1

# Multi-stage image for the runnable PRF CLI.
#
# Build stage pins the toolchain (Temurin 21 + Clojure CLI 1.12.5.1664,
# Ubuntu Noble) to match CI (.github/workflows: temurin 21). Per repo policy
# in tooling/config/docker-compose.yaml, images must be pinned and `latest` is never
# used. Before publishing to ECR, replace these tags with @sha256 digests
# (obtain via `docker buildx imagetools inspect <ref>`) exactly like the
# pinned ghcr.io/xtdb/xtdb digest in tooling/config/docker-compose.yaml.
FROM clojure:temurin-21-tools-deps-1.12.5.1664-noble AS build

WORKDIR /src

# Dependency prefetch. Cached independently of source edits; includes the
# tools.build git dependency selected by the :build alias.
COPY deps.edn ./
COPY framework/packages/ framework/packages/
RUN clojure -P -M:build

# Inputs consumed by scripts/build.clj for the runnable CLI distribution.
COPY scripts/ scripts/
COPY framework/src/ framework/src/
COPY yield_runtime_src/ yield_runtime_src/
COPY pro-rata/contract-source/ pro-rata/contract-source/
COPY framework/resources/ framework/resources/
COPY evaluation/scenarios/ evaluation/scenarios/
COPY data/ data/
COPY config/ config/

# Build the unified PRF command-line distribution.
RUN clojure -T:build uberjar :variant prf-runnable

# Runtime stage: JRE only, no build tooling, no package manager use.
FROM eclipse-temurin:21-jre-noble

# Fixed non-root identity for ECS/Fargate (read-only rootfs friendly).
RUN groupadd --gid 10001 app \
 && useradd --uid 10001 --gid app --no-create-home --shell /usr/sbin/nologin app

WORKDIR /app
COPY --from=build /src/target/prf-runnable.jar /app/app.jar

USER app

# Heap sizing derives from the Fargate task memory limit via container
# awareness; ExitOnOutOfMemoryError turns heap exhaustion into a fast,
# replaceable task instead of a wedged service.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError -Djava.awt.headless=true"

# Evidence-node emission (resolver-sim.evidence.config/artifact-dir) writes
# under the configured artifact dir, which defaults to the repo-relative
# results/test-artifacts. Redirect it to container-local ephemeral storage:
# writable by the non-root user and safe to discard on task replacement.
ENV PRF_ARTIFACT_DIR=/tmp/prf-artifacts

# Exec form keeps Java as PID 1 and forwards container signals directly.
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
CMD ["help"]
