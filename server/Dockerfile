FROM golang:1.26-alpine AS build
WORKDIR /src
COPY go.mod go.sum ./
RUN go mod download
COPY *.go ./
COPY web ./web
RUN CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o /out/tabletka .

FROM alpine:3.23
RUN adduser -D -u 10001 tabletka && mkdir /data && chown tabletka:tabletka /data
COPY --from=build /out/tabletka /usr/local/bin/tabletka
USER tabletka
ENV TABLETKA_LISTEN=:8080 TABLETKA_DB_PATH=/data/tabletka.db
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=4s --start-period=4s --retries=3 \
    CMD wget -q -O /dev/null http://127.0.0.1:8080/health || exit 1
ENTRYPOINT ["/usr/local/bin/tabletka"]
