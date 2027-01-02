package main

import (
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"sync"
	"testing"
)

var writer = strings.Repeat("w", 48)
var viewer = strings.Repeat("v", 48)

func testServer(t *testing.T, path string) *server {
	t.Helper()
	db, err := openJournal(path)
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { db.Close() })
	s, err := newServer(db, writer, viewer)
	if err != nil {
		t.Fatal(err)
	}
	return s
}

func request(h http.Handler, path, token, body string) *httptest.ResponseRecorder {
	method := "GET"
	if body != "" {
		method = "POST"
	}
	r := httptest.NewRequest(method, path, strings.NewReader(body))
	r.Header.Set("Content-Type", "application/json")
	if token != "" {
		r.Header.Set("Authorization", "Bearer "+token)
	}
	w := httptest.NewRecorder()
	h.ServeHTTP(w, r)
	return w
}

func check(t *testing.T, h http.Handler, path, token, body string, code int) *httptest.ResponseRecorder {
	t.Helper()
	w := request(h, path, token, body)
	if w.Code != code {
		t.Fatalf("%s: got %d, want %d: %.200s", path, w.Code, code, w.Body.String())
	}
	if w.Header().Get("Cache-Control") != "no-store" {
		t.Fatal("cacheable response")
	}
	return w
}

func meta(t *testing.T, h http.Handler) metadata {
	t.Helper()
	m := metadata{}
	if err := json.Unmarshal(check(t, h, "/v1/ping", writer, "", 200).Body.Bytes(), &m); err != nil {
		t.Fatal(err)
	}
	if m.Journal == "" || m.Protocol != 1 {
		t.Fatal(m)
	}
	return m
}

const dose = `{"kind":"dose","id":"a","value":{"substance":"demo","amount":25,"unit":"mg","route":"oral","timestamp_ms":100,"is_background_med":0,"is_approximate":0,"is_unknown_dose":0,"is_excluded_inventory":0}}`
const groupA = `[{"id":"s","doses":["a"]}]`
const tombstone = `{"kind":"dose","id":"a","value":null}`

func batch(journal string, base int, changes, groups string) string {
	return fmt.Sprintf(`{"journal":%q,"base":%d,"changes":[%s],"groups":%s,"live":{"levels":[]}}`, journal, base, changes, groups)
}

func TestAuthAndIsolation(t *testing.T) {
	s := testServer(t, ":memory:")
	for _, pair := range [][2]string{{"", ""}, {"tiny", ""}, {writer, writer}, {writer, "weak"}} {
		if _, err := newServer(s.db, pair[0], pair[1]); err == nil {
			t.Error("weak configuration accepted")
		}
	}
	h := s.handler()
	check(t, h, "/health", "", "", 200)
	check(t, h, "/", "", "", 200)
	for _, api := range []string{"/v1/ping", "/v1/sync", "/v1/dashboard"} {
		check(t, h, api+"?token="+writer, "", "", 401)
		check(t, h, api, "bad", "", 401)
	}
	check(t, h, "/v1/ping", viewer, "", 401)
	check(t, h, "/v1/sync", viewer, "", 401)
	check(t, h, "/v1/sync", viewer, "{}", 401)
	check(t, h, "/v1/dashboard", viewer, "", 200)
	j := meta(t, h).Journal
	custom := `{"kind":"substance","id":"c","value":{"json_blob":"{\"id\":\"c\",\"name\":\"secret custom\"}"}}`
	check(t, h, "/v1/sync", writer, batch(j, 0, dose+","+custom, groupA), 200)
	w := check(t, h, "/v1/dashboard", viewer, "", 200)
	if strings.Contains(w.Body.String(), "secret custom") || !strings.Contains(w.Body.String(), "demo") {
		t.Error(w.Body.String())
	}
	r := httptest.NewRequest("GET", "/v1/dashboard", nil)
	r.Header.Set("Authorization", "Bearer "+viewer)
	r.Header.Set("If-None-Match", w.Header().Get("ETag"))
	next := httptest.NewRecorder()
	h.ServeHTTP(next, r)
	if next.Code != 304 || next.Body.Len() != 0 {
		t.Fatal("dashboard polling")
	}
}

func TestRetryMergeDeleteAndRestart(t *testing.T) {
	path := filepath.Join(t.TempDir(), "journal.db")
	s := testServer(t, path)
	h := s.handler()
	j := meta(t, h).Journal
	one := batch(j, 0, dose, groupA)
	check(t, h, "/v1/sync", writer, one, 200)
	check(t, h, "/v1/sync", writer, one, 409) // lost response
	two := strings.ReplaceAll(dose, `"a"`, `"b"`)
	check(t, h, "/v1/sync", writer, batch(j, 0, two, groupA), 409)
	both := `[{"id":"s","doses":["a","b"]}]`
	check(t, h, "/v1/sync", writer, batch(j, 1, two, both), 200)
	check(t, h, "/v1/sync", writer, batch(j, 2, "", "null"), 200) // clock-only update
	check(t, h, "/v1/sync", writer, batch(j, 2, tombstone, `[{"id":"s","doses":["b"]}]`), 200)
	if err := s.db.Close(); err != nil {
		t.Fatal(err)
	}
	h = testServer(t, path).handler()
	m := meta(t, h)
	if m.Journal != j || m.Revision != 3 || m.ViewVersion != 4 {
		t.Fatal(m)
	}
	for cursor, n := range []int{2, 2, 1, 0} {
		w := check(t, h, fmt.Sprintf("/v1/sync?since=%d", cursor), writer, "", 200)
		var data struct{ Records []record }
		if err := json.Unmarshal(w.Body.Bytes(), &data); err != nil || len(data.Records) != n {
			t.Fatal(w.Body.String())
		}
		if cursor == 2 && string(data.Records[0].Value) != "null" {
			t.Fatal("missing deletion")
		}
	}
	check(t, h, "/v1/sync?since=4", writer, "", 409)
	if strings.Contains(check(t, h, "/v1/dashboard", viewer, "", 200).Body.String(), `"id":"a"`) {
		t.Fatal("deleted dose visible")
	}
}

func TestAtomicRejection(t *testing.T) {
	h := testServer(t, ":memory:").handler()
	j := meta(t, h).Journal
	check(t, h, "/v1/sync", writer, batch("wrong", 0, dose, groupA), 409)
	for _, body := range []string{"{}", batch(j, 0, dose, "[]"), batch(j, 0, dose+","+dose, groupA),
		batch(j, 0, strings.Replace(dose, "dose", "profiles", 1), groupA),
		batch(j, 0, strings.Replace(dose, `"amount":25`, `"amount":"oops"`, 1), groupA),
		batch(j, 0, dose, `[{"id":"s","doses":["a","a"]}]`),
		batch(j, 0, `{"kind":"dose","id":"a"}`, "[]")} {
		check(t, h, "/v1/sync", writer, body, 400)
	}
	if meta(t, h).Revision != 0 || strings.Contains(check(t, h, "/v1/sync", writer, "", 200).Body.String(), "demo") {
		t.Fatal("partial commit")
	}
}

func TestSimultaneousWriters(t *testing.T) {
	h := testServer(t, ":memory:").handler()
	payload := batch(meta(t, h).Journal, 0, dose, groupA)
	results := make(chan int, 8)
	var wg sync.WaitGroup
	for i := 0; i < 8; i++ {
		wg.Add(1)
		go func() { defer wg.Done(); results <- request(h, "/v1/sync", writer, payload).Code }()
	}
	wg.Wait()
	close(results)
	success := 0
	for code := range results {
		if code == 200 {
			success++
		} else if code != 409 {
			t.Fatal(code)
		}
	}
	if success != 1 {
		t.Fatal(success)
	}
}

func TestDashboardUpdatesAreAtomicAndSeparateFromJournalRevisions(t *testing.T) {
	h := testServer(t, ":memory:").handler()
	j := meta(t, h).Journal
	check(t, h, "/v1/sync", writer, batch(j, 0, dose, groupA), 200)
	empty := batch(j, 1, "", "null")
	withView := func(view string) string { return strings.Replace(empty, `{"levels":[]}`, view, 1) }
	const view = `{"asOf":500,"levels":[{"dose":"a","name":"demo","unit":"mg","remaining":18,"until":1500,"phases":[]}],"session":"s","chart":{"from":100,"to":1500,"mode":"body","lines":[{"name":"demo","unit":"mg","peak":25,"points":[[100,1000],[1500,0]]}]}}`
	w := check(t, h, "/v1/sync", writer, withView(view), 200)
	var reply metadata
	if json.Unmarshal(w.Body.Bytes(), &reply) != nil || !reply.HasActive || reply.Revision != 1 || reply.ViewVersion != 2 {
		t.Fatal("wrong live view acknowledgement")
	}
	before := check(t, h, "/v1/dashboard", viewer, "", 200)
	for _, bad := range []string{
		`{"levels":{}}`, `{"levels":[{}]}`,
		strings.Replace(view, "1000]", "1001]", 1),
		strings.Replace(view, "[1500,0]", "[99,0]", 1),
		strings.Replace(view, `"phases":[]`, `"phases":true`, 1),
	} {
		check(t, h, "/v1/sync", writer, withView(bad), 400)
	}
	after := check(t, h, "/v1/dashboard", viewer, "", 200)
	if before.Header().Get("ETag") != after.Header().Get("ETag") || !strings.Contains(after.Body.String(), view) {
		t.Fatal("invalid live view overwrote last good result")
	}
	check(t, h, "/v1/sync", writer, empty, 200)
	if m := meta(t, h); m.HasActive || m.Revision != 1 || m.ViewVersion != 3 {
		t.Fatal("clock update changed journal or retained active data")
	}
}

func TestNotesRoundTripAsJSON(t *testing.T) {
	h := testServer(t, ":memory:").handler()
	j := meta(t, h).Journal
	note := `{"kind":"note","id":"n","value":{"session_id":"s","timestamp_ms":100,"kind":"checkIn","text":"🪴 <проверка> & test\nline two","mood":0,"heart_rate":87.5}}`
	check(t, h, "/v1/sync", writer, batch(j, 0, dose+","+note, groupA), 200)
	for _, api := range []string{"/v1/sync", "/v1/dashboard"} {
		w := check(t, h, api, writer, "", 200)
		if w.Header().Get("Content-Type") != "application/json" || !strings.Contains(w.Body.String(), note) {
			t.Fatal("changed note", w.Body.String())
		}
	}
}
