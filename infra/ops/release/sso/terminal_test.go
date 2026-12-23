package main

import (
	"bytes"
	"context"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"strings"
	"sync/atomic"
	"testing"
	"time"

	"github.com/coder/websocket"
)

const testAgent = "123456789abcdef012345678"

func admitTerminal(t *testing.T, b *broker) {
	t.Helper()
	if err := os.WriteFile(b.grants+".terminal", []byte(b.cfg.Operators[uid].Lease+"\n"), 0600); err != nil {
		t.Fatal(err)
	}
}

func TestTerminalRoutes(t *testing.T) {
	b, groups := setup(t)
	path := terminalPath + "?" + terminalQuery(testAgent)
	upgrade := func(path string) *http.Request {
		r := request("GET", path, "")
		r.Header.Set("Upgrade", "websocket")
		return r
	}
	if b.allowed(upgrade(path), "deploy") {
		t.Fatal("terminal disabled by default")
	}
	b.cfg.Terminal = testAgent
	b.cfg.Users = []string{uid}
	if b.allowed(upgrade(path), "deploy") || strings.Contains(check(t, b, request("GET", "/deploy/user", ""), 200), testAgent) {
		t.Fatal("agent health is required for the terminal only")
	}
	admitTerminal(t, b)
	if !b.cfg.valid() || !b.allowed(upgrade(path), "deploy") {
		t.Fatal("SDK terminal request refused")
	}
	for _, p := range []string{path + "&init[command]=x", path + "&terminal=x", strings.Replace(path, "host", "container", 1),
		strings.Replace(path, testAgent, b.cfg.Host, 1), path + "&", strings.Replace(path, "[", "%5B", 1),
		strings.Replace(path, "Server", "Container", 1), strings.Replace(path, "/ws/", "/ws//", 1)} {
		if b.allowed(upgrade(p), "deploy") {
			t.Fatal("non-canonical socket request")
		}
	}
	for k, v := range map[string]string{"Origin": "null", "Sec-WebSocket-Protocol": "jwt", "X-Panel-User": "17"} {
		r := upgrade(path)
		r.Header.Set(k, v)
		if b.allowed(r, "deploy") {
			t.Fatal("unexpected client header accepted", k)
		}
	}
	groups.Store(devs)
	r := upgrade(path)
	check(t, b, r, 403)
	r.Header.Set("X-Panel-Network", "ssh")
	check(t, b, r, 403)
	groups.Store(admins)
	body := check(t, b, request("GET", "/deploy/user", ""), 200)
	if !strings.Contains(body, testAgent) || strings.Contains(body, b.cfg.Operators[uid].Lease) {
		t.Fatal("wrong terminal metadata")
	}
	for _, data := range [][]byte{nil, {0, 0}, {2}, {255}, []byte("{\"rows\":1,\"cols\":0}\xff"),
		[]byte("{\"cols\":8,\"rows\":8,\"cmd\":2}\xff"), make([]byte, 65537)} {
		if terminalInput(data) {
			t.Error("invalid input")
		}
	}
	for _, data := range [][]byte{{0}, []byte("echo ok\r\x01"), []byte("{\"rows\":24,\"cols\":80}\xff")} {
		if !terminalInput(data) {
			t.Error("valid input rejected")
		}
	}
}

func TestTerminalSession(t *testing.T) {
	for _, end := range []string{"logout", "grant", "group", "operator", "agent"} {
		t.Run(end, func(t *testing.T) {
			b, groups := setup(t)
			b.interval = 60 * time.Millisecond
			b.cfg.Terminal, b.cfg.Users = testAgent, []string{uid}
			admitTerminal(t, b)
			var revoked, promoted atomic.Bool
			closed := make(chan bool, 1)
			up := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
				if r.Header.Get("Cookie") != "" || r.Header.Get("X-TPU-User") != "" || r.Header.Get("Origin") != "" {
					t.Error("untrusted headers relayed")
				}
				if r.URL.Path == "/ws/terminal" {
					if r.URL.RawQuery != terminalQuery(testAgent)+"-"+operator+"&init[recreate]=Always" {
						t.Error("unexpected terminal identity")
					}
					conn, err := websocket.Accept(w, r, nil)
					if err != nil {
						t.Error("test Core upgrade")
						return
					}
					defer conn.CloseNow()
					ctx := r.Context()
					kind, data, err := conn.Read(ctx)
					if err != nil || kind != websocket.MessageText || string(data) != strings.Replace(greeting, "tpu-sso", key, 1) {
						t.Error("wrong server login")
						return
					}
					conn.Write(ctx, websocket.MessageText, []byte("LOGGED_IN"))
					kind, data, err = conn.Read(ctx)
					if err != nil || kind != websocket.MessageBinary || !bytes.Equal(data, []byte("id\r\x01")) {
						t.Error("PTY input")
					}
					conn.Write(ctx, websocket.MessageBinary, []byte("demo"))
					conn.Read(ctx)
					return
				}
				if r.URL.Path != "/auth/login/LoginLocalUser" && r.Header.Get("Authorization") != key {
					t.Error("missing operator credential")
				}
				user := subject{"User", operator}
				enc := json.NewEncoder(w)
				switch r.URL.Path {
				case "/auth/login/LoginLocalUser":
					io.WriteString(w, `{"type":"Jwt","data":{"jwt":"`+key+`"}}`)
				case "/user":
					enc.Encode(map[string]any{"_id": map[string]string{"$oid": operator}, "username": "tpu-web-" + uid,
						"config": map[string]string{"type": "Local"}, "enabled": true, "admin": promoted.Load(), "super_admin": false,
						"create_server_permissions": false, "create_build_permissions": false, "all": map[string]string{"server": "None"}})
				case "/read/GetPermission":
					enc.Encode(grant{Level: "Read", Specific: []string{"Terminal"}})
				case "/read/ListPermissions":
					rows := []grant{{"Read", nil, user, subject{"Server", b.cfg.Host}},
						{"Read", []string{"Terminal"}, user, subject{"Server", testAgent}}}
					for _, id := range b.cfg.Actions {
						rows = append(rows, grant{"Execute", nil, user, subject{"Action", id}})
					}
					if revoked.Load() {
						rows[1].Specific = nil
					}
					enc.Encode(rows)
				case "/read/ListServers":
					enc.Encode([]resource{{ID: b.cfg.Host, Name: "project-dev-vm"}, {ID: testAgent, Name: "dev-terminal"}})
				case "/read/ListActions":
					var actions []resource
					for name, id := range b.cfg.Actions {
						actions = append(actions, resource{ID: id, Name: name})
					}
					enc.Encode(actions)
				case "/write/DeleteTerminal":
					data, _ := io.ReadAll(r.Body)
					closed <- string(data) == `{"target":{"type":"Server","params":{"server":"`+testAgent+`"}},"terminal":"host-`+operator+`"}`
				default:
					t.Error("unexpected endpoint", r.URL.Path)
				}
			}))
			defer up.Close()
			b.targets.Deploy = up.Listener.Addr().String()
			s := httptest.NewServer(b)
			defer s.Close()
			ctx, cancel := context.WithTimeout(t.Context(), 5*time.Second)
			defer cancel()
			path := terminalPath + "?" + terminalQuery(testAgent)
			ws, _, err := websocket.Dial(ctx, s.URL+path, &websocket.DialOptions{Host: host, HTTPHeader: request("GET", path, "").Header})
			if err != nil {
				t.Fatal("client upgrade failed")
			}
			defer ws.CloseNow()
			ws.Write(ctx, websocket.MessageText, []byte(greeting))
			if _, msg, err := ws.Read(ctx); err != nil || string(msg) != "LOGGED_IN" {
				t.Fatal("upstream login confirmation")
			}
			ws.Write(ctx, websocket.MessageBinary, []byte("id\r\x01"))
			if _, msg, err := ws.Read(ctx); err != nil || string(msg) != "demo" {
				t.Fatal("PTY output")
			}
			second, response, err := websocket.Dial(ctx, s.URL+path, &websocket.DialOptions{Host: host, HTTPHeader: request("GET", path, "").Header})
			if second != nil || err == nil || response == nil || response.StatusCode != http.StatusConflict {
				t.Fatal("concurrent terminal admission")
			}
			switch end {
			case "logout":
				b.logout(session)
			case "grant":
				revoked.Store(true)
			case "group":
				groups.Store(devs)
			case "operator":
				promoted.Store(true)
			case "agent":
				if err := os.Remove(b.grants + ".terminal"); err != nil {
					t.Fatal(err)
				}
			}
			if _, _, err := ws.Read(ctx); err == nil || ctx.Err() != nil {
				t.Fatal("socket remained active")
			}
			select {
			case ok := <-closed:
				if !ok {
					t.Fatal("wrong PTY cleanup request")
				}
			case <-ctx.Done():
				t.Fatal("missing cleanup")
			}
		})
	}
}
