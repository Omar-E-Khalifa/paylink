# Build context is mock-billers/ (see docker-compose.yml), so common/ is reachable.
FROM eclipse-temurin:17-jdk AS build
WORKDIR /src
COPY common/src common/src
COPY aquaco/src aquaco/src
RUN javac -d /out $(find common/src aquaco/src -name '*.java')

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /out /app/classes
ENV PORT=9002
EXPOSE 9002
CMD ["java", "-cp", "/app/classes", "com.uni.paylink.mock.aquaco.AquaCoMock"]
