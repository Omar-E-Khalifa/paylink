# Build context is mock-billers/ (see docker-compose.yml), so common/ is reachable.
FROM eclipse-temurin:17-jdk AS build
WORKDIR /src
COPY common/src common/src
COPY electroco/src electroco/src
RUN javac -d /out $(find common/src electroco/src -name '*.java')

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /out /app/classes
ENV PORT=9001
EXPOSE 9001
CMD ["java", "-cp", "/app/classes", "com.uni.paylink.mock.electroco.ElectroCoMock"]
