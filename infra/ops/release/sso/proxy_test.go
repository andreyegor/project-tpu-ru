package main

import (
	"context"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"sync/atomic"
	"testing"
	"time"

	"github.com/coder/websocket"
)

const (
	uid      = "2147001798"
	operator = "aaaaaaaaaaaaaaaaaaaaaaaa"
	session  = cookie + "=synthetic-session-for-trial"
	key      = "synthetic-only-generated-upstream-credential"
)

func fixture() config {
	return config{
		Database:  account{"admin", key + "-db", "", ""},
		Logs:      account{"admin", key + "-log", "", ""},
		Host:      strings.Repeat("f", 24),
		Operators: map[string]account{uid: {"tpu-web-" + uid, key + "-core", operator, strings.Repeat("a", 48)}},
		Actions: map[string]string{
			"dev-deploy":             strings.Repeat("b", 24),
			"dev-maintenance-status": strings.Repeat("c", 24),
			"dev-maintenance-on":     strings.Repeat("d", 24),
			"dev-maintenance-off":    strings.Repeat("e", 24),
		},
	}
}

func request(method, path, data string) *http.Request {
	r := httptest.NewRequest(method, path, strings.NewReader(data))
	r.Host = host
	r.Header.Set("X-Panel-User", uid)
	r.Header.Set("X-Panel-Network", "external")
	r.Header.Set("Cookie", session+"; jwt=client-value; accessToken=ignored")
	r.Header.Set("Origin", origin)
	r.Header.Set("Authorization", "ignored")
	r.Header.Set("X-Api-Key", "ignored")
	r.Header.Set("X-TPU-User", "spoofed")
	return r
}

func check(t *testing.T, b *broker, r *http.Request, status int) string {
	t.Helper()
	resp := httptest.NewRecorder()
	b.ServeHTTP(resp, r)
	if resp.Code != status || strings.Contains(resp.Body.String(), key) {
		t.Fatalf("%s %s returned %d; expected %d and no credentials", r.Method, r.URL.Path, resp.Code, status)
	}
	for _, k := range []string{"Authorization", "X-Api-Key", "X-Komodo-JWT", "Set-Cookie", "Location", "X-Accel-Redirect", "Access-Control-Allow-Origin"} {
		if resp.Header().Get(k) != "" {
			t.Errorf("responded with %s", k)
		}
	}
	return resp.Body.String()
}

func TestConfig(t *testing.T) {
	cfg := fixture()
	if !cfg.valid() {
		t.Fatal("fixture rejected")
	}
	for _, id := range []string{"", "0", "001", "1 ", "+12", "-1", "2147483648"} {
		if validID(id) {
			t.Fatal("non-canonical subject")
		}
	}
	cfg.Operators["1"] = account{"tpu-web-1", key, operator, strings.Repeat("b", 48)}
	if cfg.valid() {
		t.Fatal("duplicate operator")
	}
	cfg = fixture()
	cfg.Actions["dev-deploy"] = cfg.Actions["dev-maintenance-off"]
	if cfg.valid() {
		t.Fatal("duplicate action")
	}
}

func TestPaths(t *testing.T) {
	b := newBroker(fixture(), targets{})
	for _, row := range []struct{ method, path string }{
		{"POST", "/deploy/auth/login/LoginLocalUser"}, {"POST", "/deploy/auth/manage/CreateApiKey"},
		{"GET", "/deploy/ws/terminal"}, {"GET", "/deploy/../user"}, {"GET", "/deploy/%75ser"},
		{"GET", "/deploy/user?key=test"}, {"POST", "/deploy/execute/RunCommand"},
		{"POST", "/deploy/read/InspectContainer"}, {"POST", "/deploy/write/UpdateAction"},
		{"POST", "/database/auth/login"}, {"POST", "/database/runners/start"},
		{"POST", "/database/files/get-file-real-path"}, {"POST", "/database/connections/save"},
		{"POST", "/database/query-history/read"}, {"POST", "/database/query-history/write"},
		{"GET", "/logs/api/setup"}, {"GET", "/logs/api/cloud/config"}, {"GET", "/logs/debug/pprof/"},
		{"GET", "/logs/api/hosts/trial/containers/sample/inspect"},
		{"POST", "/logs/api/hosts/test/containers/one/actions/restart"}, {"GET", "/logs/api/hosts/test/containers/one/exec"},
		{"POST", "/logs/api/token"}, {"GET", "/logs//api/token"}, {"GET", "/logs/./api/token"},
	} {
		p, _, _ := strings.Cut(row.path[1:], "/")
		if b.allowed(request(row.method, row.path, ""), p) {
			t.Error("allowed", row.path)
		}
	}
	for _, payload := range []string{`{}`, `{"action":"unreviewed"}`, `{"action":"dev-deploy","args":[]}`,
		`{"action":"dev-deploy","args":{"value":true}}`, `{"action":"dev-deploy","env":{}}`,
		`{"action":"dev-deploy"}{}`, strings.Repeat(" ", 5000)} {
		if b.allowed(request("POST", "/deploy/execute/RunAction", payload), "deploy") {
			t.Error("unexpected action accepted")
		}
	}
	for name, id := range b.cfg.Actions {
		if !b.allowed(request("POST", "/deploy/execute/RunAction", `{"action":"`+id+`","args":{}}`), "deploy") {
			t.Error("UI action refused", name)
		}
		r := request("POST", "/deploy/execute/RunAction", `{"action":"`+name+`"}`)
		if !b.allowed(r, "deploy") {
			t.Error("action rejected", name)
		}
		raw, _ := io.ReadAll(r.Body)
		if string(raw) != `{"action":"`+id+`"}` {
			t.Error("action was not rewritten to its fixed ID")
		}
	}
}

func setup(t *testing.T) (*broker, *atomic.Value) {
	t.Helper()
	group := new(atomic.Value)
	group.Store(admins)
	gateway := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Header.Get("Cookie") != session || r.Host != host || r.URL.Path != "/oauth2/auth" ||
			r.Header.Get("Authorization") != "" || r.Header.Get("X-TPU-User") != "" {
			t.Error("gateway header filtering")
			w.WriteHeader(403)
			return
		}
		w.Header().Set("X-Auth-Request-Preferred-Username", uid)
		w.Header().Set("X-Auth-Request-Groups", group.Load().(string))
		w.WriteHeader(202)
	}))
	t.Cleanup(gateway.Close)
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Header.Get("X-TPU-User") != "" || r.Header.Get("X-Api-Key") != "" ||
			r.Header.Get("X-Panel-Network") != "" || strings.Contains(r.Header.Get("Cookie"), cookie) {
			t.Error("panel header filtering")
		}
		switch r.URL.Path {
		case "/auth/login/LoginLocalUser":
			io.WriteString(w, `{"type":"Jwt","data":{"jwt":"`+key+`"}}`)
		case "/database/auth/login":
			io.WriteString(w, `{"accessToken":"`+key+`"}`)
		case "/logs/api/token":
			w.Header().Set("Set-Cookie", "jwt="+key+"; HttpOnly")
		case "/ws/update":
			ws, err := websocket.Accept(w, r, nil)
			if err != nil {
				t.Error("update upgrade failed")
				return
			}
			defer ws.CloseNow()
			ctx, cancel := context.WithTimeout(r.Context(), 5*time.Second)
			defer cancel()
			_, data, err := ws.Read(ctx)
			if err != nil || !strings.Contains(string(data), key) || strings.Contains(string(data), "tpu-sso") {
				t.Error("update credentials")
				return
			}
			ws.Write(ctx, websocket.MessageText, []byte("LOGGED_IN"))
			ws.Read(ctx)
		default:
			w.Header().Set("Set-Cookie", "secret="+key)
			w.Header().Set("Authorization", key)
			w.Header().Set("X-Accel-Redirect", "/private")
			w.Header().Set("Access-Control-Allow-Origin", "*")
			auth := r.Header.Get("Authorization")
			c := r.Header.Get("Cookie")
			switch r.URL.Path {
			case "/user":
				if auth != key || c != "" {
					t.Error("wrong Core session")
				}
				json.NewEncoder(w).Encode(map[string]any{
					"_id": map[string]string{"$oid": operator}, "username": "tpu-web-" + uid,
					"enabled": true, "admin": false, "super_admin": false, "sessions": []string{key},
				})
			case "/logs/":
				if auth != "" || c != "jwt="+key {
					t.Error("wrong Dozzle session")
				}
			case "/database/":
				if auth != "Bearer "+key || c != "" {
					t.Error("wrong DbGate session")
				}
			default:
				t.Error("unexpected upstream path", r.URL.Path)
			}
		}
	}))
	t.Cleanup(srv.Close)
	addr := srv.Listener.Addr().String()
	b := newBroker(fixture(), targets{gateway.Listener.Addr().String(), addr, addr, addr})
	b.grants = filepath.Join(t.TempDir(), "live")
	if err := os.WriteFile(b.grants, []byte(b.cfg.Operators[uid].Lease+"\n"), 0600); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(b.client.CloseIdleConnections)
	return b, group
}

func TestDirectory(t *testing.T) {
	b, _ := setup(t)
	check(t, b, request("GET", "/deploy/user", ""), 200)
	past := time.Now().Add(-2 * time.Minute)
	if err := os.Chtimes(b.grants, past, past); err != nil {
		t.Fatal(err)
	}
	check(t, b, request("GET", "/deploy/user", ""), 403)
	if err := os.WriteFile(b.grants, []byte("0"+b.cfg.Operators[uid].Lease+"\n"), 0600); err != nil {
		t.Fatal(err)
	}
	check(t, b, request("GET", "/logs/", ""), 403)
	if err := os.Remove(b.grants); err != nil {
		t.Fatal(err)
	}
	check(t, b, request("GET", "/database/", ""), 403)
}

func TestExternalDeveloper(t *testing.T) {
	b, groups := setup(t)
	b.interval = 10 * time.Millisecond
	groups.Store(devs)
	// Keep a real operator in the config, but the developer isn't one.
	other := b.cfg.Operators[uid]
	other.Username = "tpu-web-123"
	b.cfg.Operators = map[string]account{"123": other}
	if !b.cfg.valid() {
		t.Fatal("invalid developer test fixture")
	}
	file := b.grants + ".developers"
	// Synthetic vector shared with panel_sso.developer_leases.
	const lease = "1a826852c683d9aa8f5ef3320e15a537cf48579ed46da34a9817f24679a55bd4"
	if b.developerLease(uid) != lease {
		t.Fatal("developer list format mismatch")
	}
	write := func(data string) {
		t.Helper()
		if err := os.WriteFile(file, []byte(data), 0600); err != nil {
			t.Fatal(err)
		}
	}
	for _, path := range []string{"/logs/", "/database/"} {
		write(b.developerLease("123") + "\n")
		check(t, b, request("GET", path, ""), 403)
		write(lease + "\n")
		check(t, b, request("GET", path, ""), 200)
		for _, denied := range []string{"tpu-dev-testers", "tpu-dev-analysts", devs + "-other", devs + "," + admins} {
			groups.Store(denied)
			check(t, b, request("GET", path, ""), 403)
		}
		groups.Store(devs)
		past := time.Now().Add(-2 * time.Minute)
		if err := os.Chtimes(file, past, past); err != nil {
			t.Fatal(err)
		}
		check(t, b, request("GET", path, ""), 403)
	}
	write(lease + "\n")
	check(t, b, request("GET", "/deploy/user", ""), 403)
	check(t, b, request("POST", "/deploy/execute/RunAction", `{"action":"dev-deploy"}`), 403)
	ctx, done := b.bind(t.Context(), "logs", uid, "external", session)
	if ctx == nil {
		t.Fatal("developer stream denied")
	}
	defer done()
	write("") // Group removed while the signed cookie still contains it.
	select {
	case <-ctx.Done():
	case <-time.After(time.Second):
		t.Fatal("developer stream survived directory revocation")
	}
}

func TestSessions(t *testing.T) {
	b, groups := setup(t)
	b.interval = 10 * time.Millisecond
	check(t, b, request("GET", "/logs/api/updates/stream", ""), 204)
	if check(t, b, request("GET", "/logs/api/image/check", ""), 200) != "[]" {
		t.Error("unexpected image registry lookup")
	}
	check(t, b, request("GET", "/logs/api/image/check?force=true", ""), 403)
	for _, p := range []string{"/deploy/user", "/database/", "/logs/"} {
		check(t, b, request("GET", p, ""), 200)
		for _, field := range []string{"X-Panel-User", "X-Panel-Network", "Origin", "Cookie"} {
			r := request("GET", p, "")
			r.Header.Set(field, "invalid")
			check(t, b, r, 403)
		}
		r := request("GET", p, "")
		r.Header.Add("Cookie", session)
		check(t, b, r, 403)
		groups.Store(admins + "-other")
		check(t, b, request("GET", p, ""), 403)
		groups.Store(devs)
		check(t, b, request("GET", p, ""), 403)
		r = request("GET", p, "")
		r.Header.Set("X-Panel-Network", "ssh")
		status := 200
		if p == "/deploy/user" {
			status = 403
		}
		check(t, b, r, status)
		groups.Store(admins)
	}
	ctx, done := b.bind(t.Context(), "logs", uid, "external", session)
	defer done()
	groups.Store("tpu-dev-testers")
	select {
	case <-ctx.Done():
	case <-time.After(time.Second):
		t.Fatal("active stream did not observe revocation")
	}
	groups.Store(admins)
	check(t, b, request("GET", "/_logout", ""), 204)
	for _, p := range []string{"/deploy/user", "/database/", "/logs/"} {
		check(t, b, request("GET", p, ""), 403)
	}
}

func TestSocketLogout(t *testing.T) {
	b, _ := setup(t)
	s := httptest.NewServer(b)
	defer s.Close()
	ctx, cancel := context.WithTimeout(t.Context(), 4*time.Second)
	defer cancel()
	r := request("GET", "/deploy/ws/update", "")
	ws, _, err := websocket.Dial(ctx, s.URL+"/deploy/ws/update", &websocket.DialOptions{Host: host, HTTPHeader: r.Header})
	if err != nil {
		t.Fatal("browser upgrade failed")
	}
	defer ws.CloseNow()
	ws.Write(ctx, websocket.MessageText, []byte(`{"type":"Jwt","params":{"jwt":"tpu-sso"}}`))
	_, msg, err := ws.Read(ctx)
	if err != nil || string(msg) != "LOGGED_IN" {
		t.Fatal("upstream login confirmation")
	}
	b.logout(session)
	if _, _, err := ws.Read(ctx); err == nil || ctx.Err() != nil {
		t.Fatal("logout did not close subscription")
	}
}
