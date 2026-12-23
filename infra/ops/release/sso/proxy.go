package main

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"io"
	"log"
	"net/http"
	"net/http/httputil"
	"path"
	"regexp"
	"strconv"
	"strings"
	"time"

	"github.com/coder/websocket"
)

func words(s string) map[string]bool {
	m := make(map[string]bool)
	for _, name := range strings.Fields(s) {
		m[name] = true
	}
	return m
}

// Core still checks the rights of the *individual* operator. Specifically
// exclude routes for credentials, generic write calls, inspect and execution
// of arbitrary server commands. The local admin UI remains available via SSH.
var coreReads = words(`
GetAction GetActionActionState GetActionsSummary GetAlert GetAlertersSummary GetBuildersSummary
GetBuildsSummary GetCoreInfo GetDeploymentsSummary GetHistoricalServerStats GetPermission
GetProceduresSummary GetReposSummary GetResourceSyncsSummary GetServer GetServerActionState
GetServerResourceCounts GetServerState GetServersSummary GetStacksSummary GetSwarmsSummary
GetSystemInformation GetSystemStats GetUpdate GetUsername GetVersion ListActions
ListActiveResources ListAlerters ListAlerts ListAllContainers ListAllStackServices ListBuilders
ListBuilds ListComposeProjects ListContainers ListDeployments ListFullActions ListFullServers
ListImages ListNetworks ListProcedures ListRepos ListResourceSyncs ListSchedules ListServers
ListStacks ListSwarms ListTags ListUpdates ListVolumes ListPermissions
`)

var dbMethods = words(`
config/get config/get-settings config/platform-info config/changelog config/check-license apps/get-all-apps
connections/get connections/list server-connections/list-databases server-connections/version
server-connections/disconnect server-connections/ping server-connections/refresh
server-connections/server-status server-connections/server-summary
database-connections/call-method database-connections/multi-call-method database-connections/disconnect
database-connections/dispatch-database-changed-event database-connections/execute-session-query
database-connections/load-field-values database-connections/load-key-info
database-connections/load-key-table-range database-connections/ping database-connections/ping-databases
database-connections/refresh database-connections/run-operation database-connections/run-script
database-connections/save-query-result-data database-connections/save-table-data
database-connections/schema-list database-connections/server-version database-connections/sql-preview
database-connections/sql-select database-connections/status database-connections/structure
sessions/create sessions/execute-control-command sessions/execute-query sessions/execute-reader
sessions/kill sessions/ping sessions/save-query-result-data sessions/set-isolation-level
sessions/stop-loading-reader jsldata/get-info jsldata/get-rows jsldata/get-stats jsldata/exists
jsldata/load-field-values plugins/info plugins/installed
plugins/auth-types plugins/script files/list files/favorites files/get-file-themes
`)

var dbAsset = regexp.MustCompile(`^/database/(?:[a-zA-Z0-9_@.+-]+/)*[a-zA-Z0-9_@.+-]+\.(?:js|css|ico|png|svg|gif|woff2?|ttf|wasm|webmanifest|jpg|webp)$`)
var logAPI = regexp.MustCompile(`^/logs/api/(?:events/stream|containers/logs/stream|(?:labels|groups|host-groups)/[^/]+/logs/stream|hosts/[^/]+/(?:logs/stream|containers/[^/]+/logs/histogram)|profile/avatar|version|releases)$`)

func (b *broker) action(r *http.Request) bool {
	if r.Body == nil || r.ContentLength > 4096 {
		return false
	}
	var args map[string]json.RawMessage
	var action string
	dec := json.NewDecoder(io.LimitReader(r.Body, 4097))
	if dec.Decode(&args) != nil || dec.Decode(new(any)) != io.EOF ||
		json.Unmarshal(args["action"], &action) != nil {
		return false
	}
	// The pinned UI submits an empty args object from its Run Action button.
	// Discard it; no script input, override or environment can reach Core.
	if len(args) != 1 && (len(args) != 2 || string(args["args"]) != "{}") {
		return false
	}
	for name, id := range b.cfg.Actions {
		if action == name || action == id {
			// Forward a canonical request, never arbitrary Action arguments.
			body, _ := json.Marshal(map[string]string{"action": id})
			r.Body = io.NopCloser(bytes.NewReader(body))
			r.ContentLength = int64(len(body))
			r.Header.Set("Content-Type", "application/json")
			return true
		}
	}
	return false
}

func (b *broker) allowed(r *http.Request, panel string) bool {
	p := r.URL.Path
	get := r.Method == "GET" || r.Method == "HEAD"
	if !strings.HasPrefix(p, "/"+panel+"/") || strings.ContainsAny(p, "\\%;\x00\r\n") ||
		strings.TrimSuffix(p, "/") != path.Clean(p) || strings.Contains(p, "//") ||
		r.URL.RawPath != "" || r.URL.IsAbs() || r.URL.Host != "" {
		return false
	}
	if r.Header.Get("Upgrade") != "" {
		if panel != "deploy" || r.Method != "GET" || !strings.EqualFold(r.Header.Get("Upgrade"), "websocket") ||
			r.Header.Get("Sec-WebSocket-Protocol") != "" || r.Header.Get("Origin") != origin {
			return false
		}
		server := b.terminalID(r.Header.Get("X-Panel-User"))
		return p == "/deploy/ws/update" && r.URL.RawQuery == "" ||
			server != "" && p == terminalPath && r.RequestURI == terminalPath+"?"+terminalQuery(server)
	}
	switch panel {
	case "deploy":
		if r.URL.RawQuery != "" {
			return false
		}
		if get {
			return p == "/deploy/user" || p == "/deploy/version"
		}
		if r.Method != "POST" {
			return false
		}
		if p == "/deploy/execute/RunAction" {
			return b.action(r)
		}
		return p == "/deploy/auth/manage/GetUserId" || p == "/deploy/auth/login/GetLoginOptions" ||
			p == "/deploy/supporter/read/GetSupporterBranding" ||
			strings.HasPrefix(p, "/deploy/read/") && coreReads[strings.TrimPrefix(p, "/deploy/read/")]
	case "database":
		if get {
			return p == "/database/" || p == "/database/index.html" || p == "/database/stream" || dbAsset.MatchString(p)
		}
		return r.Method == "POST" && dbMethods[strings.TrimPrefix(p, "/database/")]
	case "logs":
		if get {
			if strings.HasPrefix(p, "/logs/api/") {
				return logAPI.MatchString(p)
			}
			return !strings.HasPrefix(p, "/logs/debug") && !strings.HasPrefix(p, "/logs/.well-known") &&
				!strings.HasPrefix(p, "/logs/login") && !strings.HasPrefix(p, "/logs/mcp/")
		}
		return r.Method == "POST" && (p == "/logs/api/containers/logs" || p == "/logs/api/usage") ||
			r.Method == "PATCH" && p == "/logs/api/profile"
	}
	return false
}

func (b *broker) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Cache-Control", "private, no-store")
	if r.Host != host {
		w.WriteHeader(403)
		return
	}
	session := gatewayCookie(r)
	switch r.URL.Path {
	case "/_logout":
		if r.Method == "GET" {
			b.logout(session)
		}
		w.WriteHeader(204)
		return
	case "/_ready":
		if r.Method != "GET" || r.Header.Get("X-Panel-Check") != "local" {
			w.WriteHeader(403)
			return
		}
		for _, p := range []string{"database", "logs"} {
			if token, _ := b.credential(r.Context(), p, ""); token == "" {
				w.WriteHeader(503)
				return
			}
		}
		for uid := range b.cfg.Operators {
			if token, _ := b.credential(r.Context(), "deploy", uid); token == "" {
				w.WriteHeader(503)
				return
			}
		}
		w.WriteHeader(204)
		return
	}
	panel, _, _ := strings.Cut(strings.TrimPrefix(r.URL.Path, "/"), "/")
	uid, channel := r.Header.Get("X-Panel-User"), r.Header.Get("X-Panel-Network")
	if panel != "deploy" && panel != "logs" && panel != "database" ||
		(r.Header.Get("Origin") != "" || r.Header.Get("Upgrade") != "" ||
			r.Method != "GET" && r.Method != "HEAD") && r.Header.Get("Origin") != origin ||
		panel == "deploy" && b.cfg.Operators[uid].Username == "" {
		w.WriteHeader(403)
		return
	}
	ctx, done := b.bind(r.Context(), panel, uid, channel, session)
	if ctx == nil {
		w.WriteHeader(403)
		return
	}
	defer done()
	if r.URL.Path == "/logs/api/token" && r.Method == "DELETE" {
		b.logout(session)
		w.Header().Set("Content-Type", "application/json")
		io.WriteString(w, `{"url":"/oauth2/panel-exit"}`)
		return
	}
	if r.URL.Path == "/logs/api/updates/stream" && r.Method == "GET" && r.URL.RawQuery == "" && r.Header.Get("Upgrade") == "" {
		// Dozzle starts this optional EventSource even when container changes
		// are disabled. HTTP 204 tells it to stop reconnecting.
		w.WriteHeader(http.StatusNoContent)
		return
	}
	if r.RequestURI == "/logs/api/image/check" && r.Method == "GET" && r.Header.Get("Upgrade") == "" {
		// The logs view asks for the list of available image updates. Keep
		// registry checks outside this read-only interface.
		w.Header().Set("Content-Type", "application/json")
		io.WriteString(w, "[]")
		return
	}
	if !b.allowed(r, panel) {
		w.WriteHeader(403)
		return
	}
	value, cached := b.credential(ctx, panel, uid)
	if value == "" {
		w.WriteHeader(503)
		return
	}
	if r.URL.Path == "/deploy/ws/update" {
		b.updates(ctx, w, r, value)
		return
	}
	if r.URL.Path == terminalPath {
		b.terminal(ctx, w, r, uid, value)
		return
	}
	addr, _ := b.upstream(panel, uid)
	p := &httputil.ReverseProxy{
		Transport: b.client.Transport, ErrorLog: log.New(io.Discard, "", 0),
		Rewrite: func(pr *httputil.ProxyRequest) {
			out := pr.Out
			out.URL.Scheme, out.URL.Host, out.Host = "http", addr, host
			if panel == "deploy" {
				out.URL.Path = strings.TrimPrefix(out.URL.Path, "/deploy")
			}
			out.Header = make(http.Header)
			for _, name := range []string{"Accept", "Accept-Language", "Content-Type", "Origin", "User-Agent", "Range", "If-Range"} {
				if v := pr.In.Header.Get(name); v != "" {
					out.Header.Set(name, v)
				}
			}
			out.Trailer = nil
			if panel == "database" {
				for _, name := range []string{"X-Api-Session-Id", "X-DbGate-Strmid", "X-Ui-Language"} {
					if v := pr.In.Header.Get(name); v != "" {
						out.Header.Set(name, v)
					}
				}
			}
			if panel == "logs" {
				out.Header.Set("Cookie", value)
			} else {
				out.Header.Set("Authorization", value)
			}
		},
		ModifyResponse: func(resp *http.Response) error {
			if resp.StatusCode == 401 || panel == "logs" && resp.StatusCode == 307 {
				cached.expire(value)
				return upstreamError
			}
			if resp.StatusCode == 101 || resp.StatusCode >= 300 && resp.StatusCode < 400 && resp.StatusCode != 304 {
				return errors.New("unexpected redirect")
			}
			if r.URL.Path == "/deploy/user" && r.Method == "GET" {
				if err := publicUser(resp, b.cfg.Operators[uid], value, b.terminalID(uid)); err != nil {
					cached.expire(value)
					return err
				}
			}
			for name := range resp.Header {
				switch http.CanonicalHeaderKey(name) {
				case "Content-Type", "Content-Length", "Content-Encoding", "Content-Range", "Accept-Ranges",
					"Content-Disposition", "Content-Security-Policy", "X-Content-Type-Options", "Content-Language":
				default:
					resp.Header.Del(name)
				}
			}
			resp.Trailer = nil
			return nil
		},
		ErrorHandler: func(w http.ResponseWriter, _ *http.Request, _ error) { w.WriteHeader(502) },
	}
	p.ServeHTTP(w, r.WithContext(ctx))
}

// Account management lives on the private Core only. Strip session details
// and login factors even if a future upstream includes them in its response.
func publicUser(resp *http.Response, a account, token, terminal string) error {
	var user map[string]json.RawMessage
	if resp.StatusCode != 200 || json.NewDecoder(io.LimitReader(resp.Body, 65536)).Decode(&user) != nil {
		return upstreamError
	}
	var id map[string]string
	var username string
	if json.Unmarshal(user["_id"], &id) != nil || id["$oid"] != a.ID ||
		json.Unmarshal(user["username"], &username) != nil || username != a.Username ||
		string(user["enabled"]) != "true" || string(user["admin"]) != "false" || string(user["super_admin"]) != "false" {
		return upstreamError
	}
	keep := words("_id username enabled admin super_admin all create_build_permissions create_server_permissions recents last_update_view updated_at")
	for k := range user {
		if !keep[k] {
			delete(user, k)
		}
	}
	user["config"] = json.RawMessage(`{"type":"Local","data":{}}`)
	if terminal != "" {
		user["tpu_terminal"], _ = json.Marshal(terminal)
	}
	for _, k := range []string{"sessions", "linked_logins", "external_logins", "passkey"} {
		user[k] = json.RawMessage(`[]`)
	}
	body, err := json.Marshal(user)
	if err != nil || bytes.Contains(body, []byte(token)) || bytes.Contains(body, []byte(a.Password)) {
		return upstreamError
	}
	resp.Body.Close()
	resp.Body = io.NopCloser(bytes.NewReader(body))
	resp.ContentLength = int64(len(body))
	resp.Header.Set("Content-Length", strconv.Itoa(len(body)))
	return nil
}

func (b *broker) updates(ctx context.Context, w http.ResponseWriter, r *http.Request, token string) {
	client, err := websocket.Accept(w, r, nil)
	if err != nil {
		return
	}
	defer client.CloseNow()
	client.SetReadLimit(128)
	handshake, cancel := context.WithTimeout(ctx, 6*time.Second)
	defer cancel()
	kind, first, err := client.Read(handshake)
	if err != nil || kind != websocket.MessageText || string(first) != `{"type":"Jwt","params":{"jwt":"tpu-sso"}}` {
		return
	}
	remote, _, err := websocket.Dial(handshake, "ws://"+b.targets.Deploy+"/ws/update",
		&websocket.DialOptions{HTTPClient: b.client})
	if err != nil {
		return
	}
	defer remote.CloseNow()
	remote.SetReadLimit(2 << 20)
	login := []byte(`{"type":"Jwt","params":{"jwt":"` + token + `"}}`)
	if remote.Write(handshake, websocket.MessageText, login) != nil {
		return
	}
	cancel()
	// No client data after the fixed greeting on an update subscription.
	ctx = client.CloseRead(ctx)
	for {
		kind, data, err := remote.Read(ctx)
		if err != nil || kind != websocket.MessageText || bytes.Contains(data, []byte(token)) ||
			client.Write(ctx, kind, data) != nil {
			return
		}
	}
}
