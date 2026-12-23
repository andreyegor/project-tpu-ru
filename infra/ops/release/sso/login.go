package main

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"net/url"
	"regexp"
	"strings"
	"sync"
	"time"
)

type credential struct {
	mu      sync.Mutex
	value   string
	refresh time.Time
}

var upstreamError = errors.New("panel session unavailable")
var bearer = regexp.MustCompile(`^[A-Za-z0-9_.-]{32,}$`)

func (b *broker) upstream(panel, uid string) (string, account) {
	switch panel {
	case "deploy":
		return b.targets.Deploy, b.cfg.Operators[uid]
	case "database":
		return b.targets.DB, b.cfg.Database
	case "logs":
		return b.targets.Logs, b.cfg.Logs
	}
	return "", account{}
}

// Only the fixed local login endpoints receive a credential. Never follow
// redirects and never include the request, response or error text in a log.
func (b *broker) login(ctx context.Context, panel, uid string) (string, error) {
	addr, a := b.upstream(panel, uid)
	if addr == "" || a.Username == "" || a.Password == "" {
		return "", upstreamError
	}
	ctx, cancel := context.WithTimeout(ctx, 8*time.Second)
	defer cancel()
	content := "application/json"
	var path, data string
	switch panel {
	case "deploy":
		path = "/auth/login/LoginLocalUser"
		p, _ := json.Marshal(map[string]string{"username": a.Username, "password": a.Password})
		data = string(p)
	case "database":
		path = "/database/auth/login"
		p, _ := json.Marshal(map[string]string{"amoid": "logins", "login": a.Username, "password": a.Password})
		data = string(p)
	case "logs":
		path = "/logs/api/token"
		content = "application/x-www-form-urlencoded"
		data = url.Values{"username": {a.Username}, "password": {a.Password}}.Encode()
	}
	req, _ := http.NewRequestWithContext(ctx, "POST", "http://"+addr+path, strings.NewReader(data))
	req.Header.Set("Content-Type", content)
	resp, err := b.client.Do(req)
	if err != nil {
		return "", upstreamError
	}
	defer resp.Body.Close()
	if resp.StatusCode != 200 {
		return "", upstreamError
	}
	if panel == "logs" {
		for _, c := range resp.Cookies() {
			if c.Name == "jwt" && bearer.MatchString(c.Value) {
				return "jwt=" + c.Value, nil
			}
		}
		return "", upstreamError
	}
	var reply struct {
		AccessToken string
		Type        string
		Data        struct{ JWT string }
	}
	if json.NewDecoder(io.LimitReader(resp.Body, 16384)).Decode(&reply) != nil {
		return "", upstreamError
	}
	if panel == "database" && bearer.MatchString(reply.AccessToken) {
		return "Bearer " + reply.AccessToken, nil
	}
	if panel == "deploy" && reply.Type == "Jwt" && bearer.MatchString(reply.Data.JWT) &&
		b.operator(ctx, a, reply.Data.JWT) {
		return reply.Data.JWT, nil
	}
	return "", upstreamError
}

func (b *broker) operator(ctx context.Context, a account, token string) bool {
	req, _ := http.NewRequestWithContext(ctx, "GET", "http://"+b.targets.Deploy+"/user", nil)
	req.Header.Set("Authorization", token)
	resp, err := b.client.Do(req)
	if err != nil {
		return false
	}
	defer resp.Body.Close()
	var user struct {
		Username string
		ID       struct {
			OID string `json:"$oid"`
		} `json:"_id"`
		Enabled bool
		Admin   *bool
		Super   *bool `json:"super_admin"`
	}
	return resp.StatusCode == 200 && json.NewDecoder(io.LimitReader(resp.Body, 65536)).Decode(&user) == nil &&
		user.ID.OID == a.ID && user.Username == a.Username && user.Enabled &&
		user.Admin != nil && !*user.Admin && user.Super != nil && !*user.Super
}

func (b *broker) credential(ctx context.Context, panel, uid string) (string, *credential) {
	_, a := b.upstream(panel, uid)
	if a.Username == "" {
		return "", nil
	}
	entry, _ := b.cache.LoadOrStore(panel+"/"+a.Username, &credential{})
	c := entry.(*credential)
	c.mu.Lock()
	defer c.mu.Unlock()
	if time.Now().After(c.refresh) {
		value, err := b.login(ctx, panel, uid)
		if err != nil {
			c.value, c.refresh = "", time.Now().Add(3*time.Second)
		} else {
			c.value, c.refresh = value, time.Now().Add(10*time.Minute)
		}
	}
	return c.value, c
}

func (c *credential) expire(value string) {
	c.mu.Lock()
	defer c.mu.Unlock()
	if c.value == value {
		c.refresh = time.Time{}
		c.value = ""
	}
}
