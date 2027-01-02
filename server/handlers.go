package main

import (
	"database/sql"
	"encoding/json"
	"errors"
	"io"
	"mime"
	"net/http"
	"strconv"
	"unicode/utf8"
)

const maxBody = 16 << 20

func respond(w http.ResponseWriter, v any) {
	w.Header().Set("Content-Type", "application/json")
	encoder := json.NewEncoder(w)
	// This response is served as JSON, never in an HTML document. Avoid
	// expanding large journal notes containing ampersands and angle brackets.
	encoder.SetEscapeHTML(false)
	_ = encoder.Encode(v)
}

func failed(w http.ResponseWriter) {
	http.Error(w, "database unavailable", http.StatusInternalServerError)
}

func readStatus(w http.ResponseWriter, r *http.Request, db *sql.DB) (*sql.Tx, metadata) {
	tx, err := db.BeginTx(r.Context(), nil)
	if err == nil {
		m, err := status(tx)
		if err == nil {
			return tx, m
		}
		_ = tx.Rollback()
	}
	failed(w)
	return nil, metadata{}
}

func (s *server) ping(w http.ResponseWriter, r *http.Request) {
	tx, m := readStatus(w, r, s.db)
	if tx == nil {
		return
	}
	_ = tx.Rollback()
	respond(w, m)
}

func (s *server) pull(w http.ResponseWriter, r *http.Request) {
	var since int64
	if raw := r.URL.Query().Get("since"); raw != "" {
		n, err := strconv.ParseInt(raw, 10, 64)
		if err != nil || n < 0 {
			http.Error(w, "invalid cursor", http.StatusBadRequest)
			return
		}
		since = n
	}
	tx, m := readStatus(w, r, s.db)
	if tx == nil {
		return
	}
	defer tx.Rollback()
	if since > m.Revision {
		http.Error(w, "revision unavailable", http.StatusConflict)
		return
	}
	changes, err := changed(tx, since, false)
	if err != nil {
		failed(w)
		return
	}
	_ = tx.Rollback()
	respond(w, struct {
		metadata
		Records []record `json:"records"`
	}{m, changes})
}

func (s *server) push(w http.ResponseWriter, r *http.Request) {
	if t, _, _ := mime.ParseMediaType(r.Header.Get("Content-Type")); t != "application/json" {
		http.Error(w, "expected JSON", http.StatusUnsupportedMediaType)
		return
	}
	body, err := io.ReadAll(http.MaxBytesReader(w, r.Body, maxBody))
	var tooLarge *http.MaxBytesError
	if errors.As(err, &tooLarge) {
		http.Error(w, "batch too large", http.StatusRequestEntityTooLarge)
		return
	}
	var in upload
	if err != nil || !utf8.Valid(body) || json.Unmarshal(body, &in) != nil || !in.valid() {
		http.Error(w, "invalid batch", http.StatusBadRequest)
		return
	}
	active, ok := validateView(in.Live)
	if !ok {
		http.Error(w, "invalid estimates", http.StatusBadRequest)
		return
	}

	tx, m := readStatus(w, r, s.db)
	if tx == nil {
		return
	}
	defer tx.Rollback()
	if in.Journal != m.Journal || *in.Base != m.Revision {
		http.Error(w, "pull first", http.StatusConflict)
		return
	}
	m.HasActive = active
	m.ViewVersion++
	m.Updated = m.Time
	if len(in.Changes) > 0 {
		m.Revision++
		stmt, e := tx.Prepare(`INSERT INTO records(kind,id,value,revision) VALUES(?,?,?,?)
			ON CONFLICT(kind,id) DO UPDATE SET value=excluded.value,revision=excluded.revision`)
		if e != nil {
			failed(w)
			return
		}
		defer stmt.Close()
		for _, v := range in.Changes {
			if _, err = stmt.Exec(v.Kind, v.ID, string(v.Value), m.Revision); err != nil {
				failed(w)
				return
			}
		}
		ok, e := coversJournal(tx, in.Groups)
		if e != nil {
			failed(w)
			return
		}
		if !ok {
			http.Error(w, "invalid session membership", http.StatusBadRequest)
			return
		}
		// A new device must still be able to download the entire journal,
		// including tombstones, in one bounded response.
		var size int64
		if err = tx.QueryRow("SELECT COALESCE(sum(length(CAST(value AS BLOB))+6*length(id)+100),0) FROM records").Scan(&size); err != nil {
			failed(w)
			return
		}
		if size > maxBody-1024 {
			http.Error(w, "journal too large", http.StatusRequestEntityTooLarge)
			return
		}
		groups, _ := json.Marshal(in.Groups)
		if _, err = tx.Exec("UPDATE journal SET groups_json=?,revision=?", string(groups), m.Revision); err != nil {
			failed(w)
			return
		}
	}
	_, err = tx.Exec("UPDATE journal SET live_json=?,updated=?,view_version=?", string(in.Live), m.Updated, m.ViewVersion)
	if err != nil || tx.Commit() != nil {
		failed(w)
		return
	}
	respond(w, m)
}

func (s *server) dashboard(w http.ResponseWriter, r *http.Request) {
	tx, m := readStatus(w, r, s.db)
	if tx == nil {
		return
	}
	defer tx.Rollback()
	etag := `"` + m.Journal + "-" + strconv.FormatInt(m.ViewVersion, 10) + `"`
	w.Header().Set("ETag", etag)
	if r.Header.Get("If-None-Match") == etag {
		w.WriteHeader(http.StatusNotModified)
		return
	}
	var groups, live string
	if tx.QueryRow("SELECT groups_json,live_json FROM journal").Scan(&groups, &live) != nil {
		failed(w)
		return
	}
	records, err := changed(tx, 0, true)
	if err != nil {
		failed(w)
		return
	}
	_ = tx.Rollback()
	respond(w, struct {
		metadata
		Groups  json.RawMessage `json:"groups"`
		Live    json.RawMessage `json:"live"`
		Records []record        `json:"records"`
	}{m, json.RawMessage(groups), json.RawMessage(live), records})
}
