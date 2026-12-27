// Komodo 2.4.0 has no router basename option. Adapt source modules before Vite,
// never rewrite responses on the VM. Fail the build on an unexpected upstream.
import { readFileSync, writeFileSync } from 'node:fs'

function edit(file, ...changes) {
  let source = readFileSync(file, 'utf8')
  for (const [before, after] of changes) {
    if (source.split(before).length !== 2) throw Error(`Review ${file}: ${before}`)
    source = source.replace(before, after)
  }
  writeFileSync(file, source)
}

edit('index.html', ['<link rel="manifest" href="/manifest.json" />', ''])
edit('src/main.tsx', ['|| location.origin;', '|| location.origin + "/deploy";'])
edit('src/router.tsx', ['<BrowserRouter>', '<BrowserRouter basename="/deploy">'])
for (const file of ['src/pages/login.tsx', 'src/app/topbar/index.tsx'])
  edit(file, ['/mogh-512x512.png', '/deploy/mogh-512x512.png'])
for (const page of ['alerts', 'updates'])
  edit(`src/components/${page}/details.tsx`, ['${location.origin}/', '${location.origin}/deploy/'])
edit('src/monaco.ts', ['"/schema/', '"/deploy/schema/'],
  ['fetch(`/client/', 'fetch(`/deploy/client/'], ['fetch(`/${file}', 'fetch(`/deploy/${file}'])

const ui = 'node_modules/mogh_ui/dist/auth/'
const auth = 'node_modules/mogh_auth_client/dist/'
const login = ['pathname === "/login" || pathname === "/login/"',
               'pathname === "/deploy/login" || pathname === "/deploy/login/"']
edit(ui + 'external-flow.js', login)
edit(ui + 'login/providers.js', ['`/icons/', '`/deploy/icons/'])
// A document navigation after login would discard the in-memory token.
// For local login notify the already mounted BrowserRouter about the new path.
edit(ui + 'login/index.js',
  ['location.replace(backtoPath())', `{
    history.replaceState(history.state, "", "/deploy" + backtoPath());
    window.dispatchEvent(new PopStateEvent("popstate", { state: history.state }));
  }`],
  ['    sanitizeQuery();\n    onSuccess(res);', '    removeQueryParams("totp", "passkey");\n    onSuccess(res);'],
  ['  isLoginPath\n', '  isLoginPath, removeQueryParams\n'])
edit(ui + 'accounts.js', ['`/login?', '`/deploy/login?'], ['location.pathname +', 'location.pathname.slice(7) +'])
// On the OIDC callback the router is still waiting for the exchange. Clean
// the URL in place before notifying token subscribers so it mounts once.
edit(ui + 'hooks.js', ['`/login?', '`/deploy/login?'],
  ['    MoghAuth.LOGIN_TOKENS.add_and_change(jwt);\n    sanitizeQueryInner(search);',
   '    removeQueryParams("redeem_ready", "totp", "passkey");\n    MoghAuth.LOGIN_TOKENS.add_and_change(jwt);'],
  ['    location.pathname + location.search + location.hash', '    location.pathname.slice(7) + location.search + location.hash'])
edit(auth + 'lib.js', login, ['location.origin + safeBackto()', 'location.origin + "/deploy" + safeBackto()'])
// Never persist a Komodo JWT in Web Storage shared with the storefront.
// A reload repeats the native OIDC flow using the existing Authentik session.
edit(auth + 'tokens.js', ['const resolved = resolveStorage(key);', 'const resolved = createMemoryStorage();'])
