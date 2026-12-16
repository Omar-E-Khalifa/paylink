# Build context is mock-billers/ (see docker-compose.yml), so common/ is reachable.
FROM eclipse-temurin:17-jdk AS build
WORKDIR /src
COPY common/src common/src
COPY topupnet/src topupnet/src
RUN javac -d /out $(find common/src topupnet/src -name '*.java')

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /out /app/classes
ENV PORT=9003 CALLBACK_DELAY_MS=5000
EXPOSE 9003
CMD ["java", "-cp", "/app/classes", "com.uni.paylink.mock.topupnet.TopUpNetMock"]
