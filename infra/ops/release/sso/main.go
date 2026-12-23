// Private dev panel proxy. Only systemd opens a listener, a Unix socket for
// Nginx. There is no route from the public virtual hosts to the control URLs.
package main

import (
	"context"
	"crypto/hmac"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"io"
	"log"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"regexp"
	"runtime"
	"strconv"
	"strings"
	"sync"
	"time"
)

const (
	host   = "devproject.red.tpu.ru"
	origin = "https://" + host
	cookie = "__Secure-tpu_dev"
	admins = "tpu-dev-admins"
	devs   = "tpu-dev-developers"
)

type account struct {
	Username string `json:"username"`
	Password string `json:"password"`
	ID       string `json:"id,omitempty"`
	Lease    string `json:"lease,omitempty"`
}

type config struct {
	Database  account            `json:"database"`
	Logs      account            `json:"logs"`
	Operators map[string]account `json:"operators"`
	Actions   map[string]string  `json:"actions"`
	Host      string             `json:"host"`
	Terminal  string             `json:"terminal"`
	Users     []string           `json:"terminal_users"`
}

type targets struct {
	Gateway string `json:"gateway"`
	Deploy  string `json:"deploy"`
	Logs    string `json:"logs"`
	DB      string `json:"database"`
}

var objectID = regexp.MustCompile(`^[0-9a-f]{24}$`)
var leaseID = regexp.MustCompile(`^[0-9a-f]{48}$`)

func validID(uid string) bool {
	n, err := strconv.ParseUint(uid, 10, 31)
	return err == nil && n > 0 && strconv.FormatUint(n, 10) == uid
}

func (cfg *config) valid() bool {
	if cfg.Database.Username != "admin" || cfg.Database.Password == "" ||
		cfg.Logs.Username != "admin" || len(cfg.Logs.Password) < 32 ||
		len(cfg.Actions) != 4 || len(cfg.Operators) == 0 || len(cfg.Operators) > 100 || !objectID.MatchString(cfg.Host) ||
		(cfg.Terminal != "") != (len(cfg.Users) > 0) {
		return false
	}
	seen := map[string]bool{cfg.Host: true}
	if cfg.Terminal != "" {
		if !objectID.MatchString(cfg.Terminal) || seen[cfg.Terminal] {
			return false
		}
		seen[cfg.Terminal] = true
	}
	for _, uid := range cfg.Users {
		if cfg.Operators[uid].ID == "" || seen[uid] {
			return false
		}
		seen[uid] = true
	}
	for _, name := range []string{"dev-deploy", "dev-maintenance-status", "dev-maintenance-on", "dev-maintenance-off"} {
		if !objectID.MatchString(cfg.Actions[name]) || seen[cfg.Actions[name]] {
			return false
		}
		seen[cfg.Actions[name]] = true
	}
	for uid, a := range cfg.Operators {
		if !validID(uid) || a.Username != "tpu-web-"+uid || len(a.Password) < 32 || !objectID.MatchString(a.ID) || seen[a.ID] ||
			!leaseID.MatchString(a.Lease) || seen[a.Lease] {
			return false
		}
		seen[a.ID] = true
		seen[a.Lease] = true
	}
	return true
}

type broker struct {
	cfg      config
	targets  targets
	client   *http.Client
	interval time.Duration
	grants   string
	cache    sync.Map // at most one credential per configured upstream account
	shells   sync.Map // one PTY per operator, including the cleanup interval
	mu       sync.Mutex
	seen     map[[32]byte]time.Time
	revoked  map[[32]byte]time.Time
	active   map[[32]byte]map[*context.CancelFunc]bool
}

func newBroker(cfg config, t targets) *broker {
	return &broker{cfg: cfg, targets: t, interval: 15 * time.Second, grants: "/run/project-dev-sso.live",
		seen: make(map[[32]byte]time.Time), revoked: make(map[[32]byte]time.Time),
		active: make(map[[32]byte]map[*context.CancelFunc]bool),
		client: &http.Client{Transport: &http.Transport{
			DialContext:         (&net.Dialer{Timeout: 3 * time.Second}).DialContext,
			MaxIdleConnsPerHost: 12, IdleConnTimeout: 30 * time.Second,
			ResponseHeaderTimeout: 90 * time.Second, DisableCompression: true,
		}, CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }},
	}
}

func readFile(name string, dst any) error {
	file, err := os.Open(filepath.Join(os.Getenv("CREDENTIALS_DIRECTORY"), name))
	if err != nil {
		return err
	}
	defer file.Close()
	dec := json.NewDecoder(io.LimitReader(file, 128*1024))
	dec.DisallowUnknownFields()
	if dec.Decode(dst) != nil || dec.Decode(new(any)) != io.EOF {
		return errors.New("invalid service configuration")
	}
	return nil
}

func serve() error {
	t := targets{"127.0.0.1:4180", "127.0.0.1:9120", "127.0.0.1:8083", "127.0.0.1:8081"}
	var cfg config
	if os.Geteuid() == 0 || os.Getenv("CREDENTIALS_DIRECTORY") == "" ||
		readFile("panels.json", &cfg) != nil || !cfg.valid() {
		return errors.New("credentials unavailable")
	}
	if len(os.Args) != 1 || os.Getenv("LISTEN_FDS") != "1" ||
		os.Getenv("LISTEN_PID") != strconv.Itoa(os.Getpid()) {
		return errors.New("expected systemd socket")
	}
	f := os.NewFile(3, "systemd")
	listener, err := net.FileListener(f)
	f.Close()
	if err == nil && (listener.Addr().Network() != "unix" || listener.Addr().String() != "/run/project-dev-sso.sock") {
		return errors.New("invalid listener")
	}
	if err != nil {
		return errors.New("socket unavailable")
	}
	b := newBroker(cfg, t)
	server := &http.Server{Handler: b, MaxHeaderBytes: 16384,
		ReadHeaderTimeout: 5 * time.Second, ReadTimeout: 30 * time.Second, IdleTimeout: 15 * time.Second,
		ErrorLog: log.New(io.Discard, "", 0)}
	return server.Serve(listener)
}

func main() {
	if serve() != nil {
		log.Print("Private dev panel service stopped; check the socket and credentials")
		os.Exit(1)
	}
}

func gatewayCookie(r *http.Request) string {
	values := r.CookiesNamed(cookie)
	if len(values) != 1 || len(values[0].Value) < 16 || len(values[0].Value) > 4096 {
		return ""
	}
	return cookie + "=" + values[0].Value
}

// OIDC cookies contain a group snapshot. Check an independently refreshed
// root-owned list too so that demotions also close already-open web sockets.
func (b *broker) admitted(uid, file string) bool {
	a, ok := b.cfg.Operators[uid]
	return ok && a.Lease != "" && currentLease(file, a.Lease, 5000)
}

func (b *broker) developerLease(uid string) string {
	// Match panel_sso.developer_leases without exposing TPU IDs in /run.
	mac := hmac.New(sha256.New, []byte(b.cfg.Logs.Password))
	mac.Write([]byte("project-dev-panels/v1:" + uid))
	return hex.EncodeToString(mac.Sum(nil))
}

func currentLease(file, lease string, limit int64) bool {
	f, err := os.Open(file)
	if err != nil {
		return false
	}
	defer f.Close()
	st, err := f.Stat()
	if err != nil || !st.Mode().IsRegular() || runtime.GOOS == "linux" && st.Mode().Perm()&0022 != 0 || st.Size() > limit ||
		time.Since(st.ModTime()) < -2*time.Second || time.Since(st.ModTime()) > 80*time.Second {
		return false
	}
	data, err := io.ReadAll(io.LimitReader(f, limit+1))
	return err == nil && int64(len(data)) <= limit && strings.Contains("\n"+string(data), "\n"+lease+"\n")
}

// Independently compare the auth_request subject against the signed gateway
// session. Only Nginx sets the network classification and the expected subject.
func (b *broker) authorized(ctx context.Context, panel, uid, channel, session string) bool {
	if !validID(uid) || session == "" || channel != "ssh" && channel != "external" {
		return false
	}
	developerPanel := panel == "logs" || panel == "database"
	groups := admins
	if developerPanel {
		groups += "," + devs
	} else if panel != "deploy" {
		return false
	}
	ctx, cancel := context.WithTimeout(ctx, 4*time.Second)
	defer cancel()
	req, _ := http.NewRequestWithContext(ctx, "GET", "http://"+b.targets.Gateway+
		"/oauth2/auth?allowed_groups="+groups, nil)
	req.Host = host
	req.Header.Set("Cookie", session)
	req.Header.Set("X-Forwarded-Proto", "https")
	req.Header.Set("X-Forwarded-Host", host)
	resp, err := b.client.Do(req)
	if err != nil {
		return false
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusAccepted ||
		resp.Header.Get("X-Auth-Request-Preferred-Username") != uid {
		return false
	}
	var admin, developer bool
	for _, value := range resp.Header.Values("X-Auth-Request-Groups") {
		for _, group := range strings.Split(value, ",") {
			switch strings.TrimSpace(group) {
			case admins:
				admin = true
			case devs:
				developer = true
			}
		}
	}
	// A dual-role operator may not fall back to an external developer
	// grant after revocation. Keep the existing SSH-only path independent.
	if developerPanel && developer && channel == "ssh" {
		return true
	}
	if admin {
		return b.admitted(uid, b.grants)
	}
	return developerPanel && developer && currentLease(b.grants+".developers", b.developerLease(uid), 65000)
}

func (b *broker) logout(session string) {
	if session == "" {
		return
	}
	key := sha256.Sum256([]byte(session))
	b.mu.Lock()
	defer b.mu.Unlock()
	for cancel := range b.active[key] {
		(*cancel)()
	}
	now := time.Now()
	for k, end := range b.revoked {
		if now.After(end) {
			delete(b.revoked, k)
		}
	}
	if _, ok := b.seen[key]; ok {
		delete(b.seen, key)
		b.revoked[key] = now.Add(16 * time.Minute)
	}
}

// Active streams are subject to expiry too. A logout mirror cancels active
// requests, including event streams and WebSockets, without delaying logout.
func (b *broker) bind(ctx context.Context, name, uid, channel, session string) (context.Context, func()) {
	if !b.authorized(ctx, name, uid, channel, session) {
		return nil, nil
	}
	key := sha256.Sum256([]byte(session))
	b.mu.Lock()
	defer b.mu.Unlock()
	now := time.Now()
	if now.Before(b.revoked[key]) || len(b.active[key]) >= 64 {
		return nil, nil
	}
	if _, ok := b.seen[key]; !ok {
		for _, entries := range []map[[32]byte]time.Time{b.seen, b.revoked} {
			for k, end := range entries {
				if now.After(end) {
					delete(entries, k)
				}
			}
		}
		if len(b.seen)+len(b.revoked) >= 4096 {
			return nil, nil
		}
		b.seen[key] = now.Add(16 * time.Minute)
	}
	if b.active[key] == nil {
		b.active[key] = make(map[*context.CancelFunc]bool)
	}
	ctx, cancel := context.WithTimeout(ctx, 15*time.Minute)
	b.active[key][&cancel] = true
	go func() {
		ticker := time.NewTicker(b.interval)
		defer ticker.Stop()
		for {
			select {
			case <-ctx.Done():
				return
			case <-ticker.C:
				if !b.authorized(ctx, name, uid, channel, session) {
					cancel()
					return
				}
			}
		}
	}()
	return ctx, func() {
		cancel()
		b.mu.Lock()
		defer b.mu.Unlock()
		delete(b.active[key], &cancel)
		if len(b.active[key]) == 0 {
			delete(b.active, key)
		}
	}
}
