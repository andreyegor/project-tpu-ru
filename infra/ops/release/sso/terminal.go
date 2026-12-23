package main

import (
	"bytes"
	"context"
	"encoding/json"
	"io"
	"net/http"
	"slices"
	"time"

	"github.com/coder/websocket"
)

const terminalPath = "/deploy/ws/terminal"
const greeting = `{"type":"Jwt","params":{"jwt":"tpu-sso"}}`

func (b *broker) terminalID(uid string) string {
	if b.cfg.Terminal != "" && slices.Contains(b.cfg.Users, uid) && b.admitted(uid, b.grants+".terminal") {
		return b.cfg.Terminal
	}
	return ""
}

func terminalQuery(server string) string {
	return "target[type]=Server&target[params][server]=" + server + "&terminal=host"
}

// This is never an HTTP forwarder. All paths and request bodies come from
// the checks below; the client may neither select a command nor supply init.
func (b *broker) rpc(ctx context.Context, token, path, body string, value any) bool {
	method := http.MethodPost
	if body == "" {
		method = http.MethodGet
	}
	req, err := http.NewRequestWithContext(ctx, method, "http://"+b.targets.Deploy+path, bytes.NewBufferString(body))
	if err != nil {
		return false
	}
	req.Header.Set("Authorization", token)
	req.Header.Set("Content-Type", "application/json")
	res, err := b.client.Do(req)
	if err != nil {
		return false
	}
	defer res.Body.Close()
	if res.StatusCode != 200 {
		return false
	}
	if value == nil {
		return true
	}
	raw, err := io.ReadAll(io.LimitReader(res.Body, 262145))
	return err == nil && len(raw) <= 262144 && json.Unmarshal(raw, value) == nil
}

type subject struct {
	Type string `json:"type"`
	ID   string `json:"id"`
}

type grant struct {
	Level    string   `json:"level"`
	Specific []string `json:"specific"`
	User     subject  `json:"user_target"`
	Resource subject  `json:"resource_target"`
}

type resource struct {
	ID  string `json:"id"`
	OID struct {
		Value string `json:"$oid"`
	} `json:"_id"`
	Name string `json:"name"`
}

func (b *broker) inventory(ctx context.Context, token, path string, want map[string]string) bool {
	var rows []resource
	if !b.rpc(ctx, token, path, `{"limit":0}`, &rows) || len(rows) != len(want) {
		return false
	}
	for _, row := range rows {
		id := row.ID
		if id == "" {
			id = row.OID.Value
		}
		if id == "" || want[row.Name] != id {
			return false
		}
		delete(want, row.Name)
	}
	return len(want) == 0
}

// A signed session is admitted only by the TPU provider's current-session
// TOTP policy. bind() also checks the current directory and group on each tick.
// Core independently enforces resource rights, which are audited here too.
func (b *broker) terminalRights(ctx context.Context, uid, token string) bool {
	a, server := b.cfg.Operators[uid], b.terminalID(uid)
	if server == "" || a.ID == "" || token == "" {
		return false
	}
	ctx, cancel := context.WithTimeout(ctx, 5*time.Second)
	defer cancel()
	var u struct {
		Username string
		OID      struct {
			Value string `json:"$oid"`
		} `json:"_id"`
		Config struct{ Type string }
		All    map[string]string
		Active bool  `json:"enabled"`
		Admin  *bool `json:"admin"`
		Super  *bool `json:"super_admin"`
		Build  *bool `json:"create_build_permissions"`
		Server *bool `json:"create_server_permissions"`
	}
	if !b.rpc(ctx, token, "/user", "", &u) || u.Username != a.Username || u.OID.Value != a.ID ||
		u.Config.Type != "Local" || !u.Active || u.All == nil {
		return false
	}
	for _, flag := range []*bool{u.Admin, u.Super, u.Build, u.Server} {
		if flag == nil || *flag {
			return false
		}
	}
	for _, level := range u.All {
		if level != "None" {
			return false
		}
	}
	var right grant
	if !b.rpc(ctx, token, "/read/GetPermission", `{"target":{"type":"Server","id":"`+server+`"}}`, &right) ||
		right.Level != "Read" || !slices.Equal(right.Specific, []string{"Terminal"}) {
		return false
	}
	expected := map[subject]string{{"Server", b.cfg.Host}: "Read", {"Server", server}: "Read"}
	actions := make(map[string]string)
	for name, id := range b.cfg.Actions {
		expected[subject{"Action", id}] = "Execute"
		actions[name] = id
	}
	var permissions []grant
	if !b.rpc(ctx, token, "/read/ListPermissions", `{}`, &permissions) {
		return false
	}
	for _, item := range permissions {
		if item.Level == "None" && len(item.Specific) == 0 {
			continue
		}
		var specific []string
		if item.Resource.ID == server {
			specific = []string{"Terminal"}
		}
		if item.User != (subject{"User", a.ID}) || item.Level == "" ||
			expected[item.Resource] != item.Level || !slices.Equal(item.Specific, specific) {
			return false
		}
		delete(expected, item.Resource)
	}
	return len(expected) == 0 &&
		b.inventory(ctx, token, "/read/ListServers", map[string]string{"project-dev-vm": b.cfg.Host, "dev-terminal": server}) &&
		b.inventory(ctx, token, "/read/ListActions", actions)
}

func (b *broker) discardTerminal(token, server, name string) {
	ctx, cancel := context.WithTimeout(context.Background(), 4*time.Second)
	defer cancel()
	// A revoked token may no longer be allowed to delete the PTY. The next
	// login always replaces it, and host isolation is checked independently.
	b.rpc(ctx, token, "/write/DeleteTerminal",
		`{"target":{"type":"Server","params":{"server":"`+server+`"}},"terminal":"`+name+`"}`, nil)
}

func terminalInput(data []byte) bool {
	if len(data) == 0 || len(data) > 65536 {
		return false
	}
	switch data[len(data)-1] {
	case 0:
		return len(data) == 1
	case 1:
		return true
	case 255:
		var dimensions map[string]uint16
		return len(data) <= 96 && json.Unmarshal(data[:len(data)-1], &dimensions) == nil &&
			len(dimensions) == 2 && dimensions["rows"] > 0 && dimensions["cols"] > 0 &&
			dimensions["rows"] <= 1000 && dimensions["cols"] <= 1000
	}
	return false
}

func (b *broker) terminal(ctx context.Context, w http.ResponseWriter, r *http.Request, uid, token string) {
	server := b.terminalID(uid)
	if server == "" || !b.terminalRights(ctx, uid, token) {
		w.WriteHeader(403)
		return
	}
	if _, busy := b.shells.LoadOrStore(uid, true); busy {
		w.WriteHeader(409)
		return
	}
	defer b.shells.Delete(uid)
	client, err := websocket.Accept(w, r, nil)
	if err != nil {
		return
	}
	defer client.CloseNow()
	client.SetReadLimit(65536)
	handshake, end := context.WithTimeout(ctx, 8*time.Second)
	defer end()
	kind, data, err := client.Read(handshake)
	if err != nil || kind != websocket.MessageText || string(data) != greeting || b.terminalID(uid) != server {
		return
	}
	operator := b.cfg.Operators[uid].ID
	addr := "ws://" + b.targets.Deploy + "/ws/terminal?" + terminalQuery(server) + "-" + operator + "&init[recreate]=Always"
	up, _, err := websocket.Dial(handshake, addr, &websocket.DialOptions{HTTPClient: b.client})
	if err != nil {
		return
	}
	defer b.discardTerminal(token, server, "host-"+operator)
	defer up.CloseNow()
	up.SetReadLimit(2 << 20)
	if up.Write(handshake, websocket.MessageText, []byte(`{"type":"Jwt","params":{"jwt":"`+token+`"}}`)) != nil {
		return
	}
	kind, data, err = up.Read(handshake)
	if err != nil || kind != websocket.MessageText || string(data) != "LOGGED_IN" ||
		client.Write(handshake, kind, data) != nil {
		return
	}
	end()
	session, closeSession := context.WithCancel(ctx)
	defer closeSession()
	go func() {
		defer closeSession()
		tick := time.NewTicker(b.interval)
		defer tick.Stop()
		for {
			select {
			case <-session.Done():
				return
			case <-tick.C:
				if !b.terminalRights(session, uid, token) {
					return
				}
			}
		}
	}()
	go func() {
		defer closeSession()
		for {
			mode, frame, err := client.Read(session)
			if err != nil || mode != websocket.MessageBinary || !terminalInput(frame) ||
				up.Write(session, mode, frame) != nil {
				return
			}
		}
	}()
	for {
		mode, frame, err := up.Read(session)
		if err != nil || mode != websocket.MessageBinary || bytes.Contains(frame, []byte(token)) ||
			client.Write(session, mode, frame) != nil {
			return
		}
	}
}
