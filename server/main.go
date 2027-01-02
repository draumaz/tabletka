// Tabletka serves one private journal and its read-only browser view.
package main

import (
	"context"
	"crypto/subtle"
	"database/sql"
	"embed"
	"errors"
	"io/fs"
	"log"
	"net/http"
	"os"
	"os/signal"
	"strings"
	"syscall"
	"time"
)

//go:embed web
var site embed.FS

type server struct {
	db             *sql.DB
	writer, viewer string
}

func validToken(token string) bool {
	if len(token) < 32 || len(token) > 256 {
		return false
	}
	for _, c := range token {
		if c < 33 || c > 126 {
			return false
		}
	}
	return true
}

func newServer(db *sql.DB, writer, viewer string) (*server, error) {
	if !validToken(writer) {
		return nil, errors.New("set TABLETKA_AUTH_TOKEN to a random token of at least 32 printable ASCII characters without spaces")
	}
	if viewer != "" && (!validToken(viewer) || writer == viewer) {
		return nil, errors.New("TABLETKA_VIEW_TOKEN must be a separate random token of at least 32 characters")
	}
	return &server{db, writer, viewer}, nil
}

func (s *server) authorized(handler http.HandlerFunc, allowViewer bool) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		token, bearer := strings.CutPrefix(r.Header.Get("Authorization"), "Bearer ")
		matches := func(secret string) bool {
			return secret != "" && subtle.ConstantTimeCompare([]byte(secret), []byte(token)) == 1
		}
		if !bearer || !(matches(s.writer) || (allowViewer && matches(s.viewer))) {
			w.Header().Set("WWW-Authenticate", "Bearer")
			http.Error(w, "unauthorized", http.StatusUnauthorized)
			return
		}
		handler(w, r)
	}
}

func (s *server) handler() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /health", func(w http.ResponseWriter, r *http.Request) {
		if s.db.PingContext(r.Context()) != nil {
			http.Error(w, "unavailable", http.StatusServiceUnavailable)
			return
		}
		_, _ = w.Write([]byte("ok\n"))
	})
	mux.HandleFunc("GET /v1/ping", s.authorized(s.ping, false))
	mux.HandleFunc("GET /v1/sync", s.authorized(s.pull, false))
	mux.HandleFunc("POST /v1/sync", s.authorized(s.push, false))
	mux.HandleFunc("GET /v1/dashboard", s.authorized(s.dashboard, true))
	mux.HandleFunc("GET /v1/", http.NotFound)
	web, _ := fs.Sub(site, "web")
	mux.Handle("GET /", http.FileServerFS(web))
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		h := w.Header()
		h.Set("Cache-Control", "no-store")
		h.Set("Referrer-Policy", "no-referrer")
		h.Set("X-Content-Type-Options", "nosniff")
		h.Set("X-Frame-Options", "DENY")
		h.Set("Content-Security-Policy", "default-src 'self'; base-uri 'none'; object-src 'none'; frame-ancestors 'none'; form-action 'none'; connect-src 'self'")
		mux.ServeHTTP(w, r)
	})
}

func main() {
	path := os.Getenv("TABLETKA_DB_PATH")
	if path == "" {
		path = "tabletka.db"
	}
	addr := os.Getenv("TABLETKA_LISTEN")
	if addr == "" {
		addr = "127.0.0.1:8080"
	}
	syscall.Umask(0077)
	db, err := openJournal(path)
	if err != nil {
		log.Fatal(err)
	}
	defer db.Close()
	app, err := newServer(db, os.Getenv("TABLETKA_AUTH_TOKEN"), os.Getenv("TABLETKA_VIEW_TOKEN"))
	if err != nil {
		log.Fatal(err)
	}
	s := &http.Server{
		Addr: addr, Handler: app.handler(),
		ReadHeaderTimeout: 5 * time.Second, ReadTimeout: 60 * time.Second,
		WriteTimeout: 90 * time.Second, IdleTimeout: 60 * time.Second, MaxHeaderBytes: 16 << 10,
	}
	ctx, cancel := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer cancel()
	fail := make(chan error, 1)
	go func() { fail <- s.ListenAndServe() }()
	log.Printf("Tabletka listening on %s", addr)
	select {
	case err := <-fail:
		log.Fatal(err)
	case <-ctx.Done():
		timeout, stop := context.WithTimeout(context.Background(), 10*time.Second)
		defer stop()
		if err := s.Shutdown(timeout); err != nil {
			log.Print(err)
		}
	}
}
