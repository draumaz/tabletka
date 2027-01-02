package main

import (
	"crypto/rand"
	"database/sql"
	"encoding/hex"
	"encoding/json"
	"time"

	_ "modernc.org/sqlite"
)

func openJournal(path string) (*sql.DB, error) {
	db, err := sql.Open("sqlite", path)
	if err != nil {
		return nil, err
	}
	// All operations (including dashboard reads) see one consistent revision.
	db.SetMaxOpenConns(1)
	id := make([]byte, 16)
	if _, err = rand.Read(id); err == nil {
		_, err = db.Exec(`
			PRAGMA journal_mode=WAL;
			PRAGMA synchronous=FULL;
			PRAGMA busy_timeout=5000;
			CREATE TABLE IF NOT EXISTS journal (
				singleton INTEGER PRIMARY KEY CHECK (singleton=1),
				id TEXT NOT NULL, revision INTEGER NOT NULL DEFAULT 0,
				view_version INTEGER NOT NULL DEFAULT 0, updated INTEGER NOT NULL DEFAULT 0,
				groups_json TEXT NOT NULL DEFAULT '[]', live_json TEXT NOT NULL DEFAULT '{}'
			);
			CREATE TABLE IF NOT EXISTS records (
				kind TEXT NOT NULL, id TEXT NOT NULL, value TEXT NOT NULL,
				revision INTEGER NOT NULL, PRIMARY KEY(kind,id)
			);
			CREATE INDEX IF NOT EXISTS changed ON records(revision);
			INSERT OR IGNORE INTO journal(singleton,id) VALUES(1, ?);`, hex.EncodeToString(id))
	}
	if err != nil {
		db.Close()
		return nil, err
	}
	return db, nil
}

type metadata struct {
	HasActive   bool   `json:"hasActive"`
	Protocol    int    `json:"protocol"`
	Journal     string `json:"journal"`
	Revision    int64  `json:"revision"`
	ViewVersion int64  `json:"viewVersion"`
	Updated     int64  `json:"updated"`
	Time        int64  `json:"time"`
}

func status(tx *sql.Tx) (metadata, error) {
	m := metadata{Protocol: 1, Time: time.Now().UnixMilli()}
	err := tx.QueryRow("SELECT id,revision,view_version,updated,COALESCE(json_array_length(live_json,'$.levels'),0)>0 FROM journal").Scan(
		&m.Journal, &m.Revision, &m.ViewVersion, &m.Updated, &m.HasActive)
	return m, err
}

type record struct {
	Kind  string          `json:"kind"`
	ID    string          `json:"id"`
	Value json.RawMessage `json:"value"` // Explicit JSON null is a durable deletion.
}

type group struct {
	ID    string   `json:"id"`
	Doses []string `json:"doses"`
}

type upload struct {
	Journal string          `json:"journal"`
	Base    *int64          `json:"base"`
	Changes []record        `json:"changes"`
	Groups  []group         `json:"groups"`
	Live    json.RawMessage `json:"live"`
}

func changed(tx *sql.Tx, since int64, dashboard bool) ([]record, error) {
	query := "SELECT kind,id,value FROM records WHERE revision > ?"
	if dashboard {
		query += " AND value != 'null' AND kind IN ('dose','session','note')"
	}
	rows, err := tx.Query(query+" ORDER BY revision,kind,id", since)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := make([]record, 0)
	for rows.Next() {
		var r record
		var raw string
		if err := rows.Scan(&r.Kind, &r.ID, &raw); err != nil {
			return nil, err
		}
		r.Value = json.RawMessage(raw)
		out = append(out, r)
	}
	return out, rows.Err()
}

// Groups are the app's duration-aware session boundaries. Require the projection
// to cover every dose exactly once in the same transaction as the changes.
func coversJournal(tx *sql.Tx, groups []group) (bool, error) {
	seen := make(map[string]bool)
	ids := make(map[string]bool)
	for _, g := range groups {
		if !validID(g.ID) || seen[g.ID] || len(g.Doses) == 0 {
			return false, nil
		}
		seen[g.ID] = true
		for _, id := range g.Doses {
			if ids[id] {
				return false, nil
			}
			ids[id] = true
		}
	}
	rows, err := tx.Query("SELECT id FROM records WHERE kind='dose' AND value != 'null'")
	if err != nil {
		return false, err
	}
	defer rows.Close()
	for rows.Next() {
		var id string
		if err := rows.Scan(&id); err != nil {
			return false, err
		}
		if !ids[id] {
			return false, nil
		}
		delete(ids, id)
	}
	return len(ids) == 0, rows.Err()
}
