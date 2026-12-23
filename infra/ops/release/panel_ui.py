"""Local UI adaptations for the pinned Komodo 2.4.0 and DbGate 7.4.0 images.

Never search/replace arbitrary responses. Only these exact static resources
are adapted. All other assets still come from Core, under the same ACL.
"""
import http.client
import os

import komodo
from common import digest, inspect, pin, require

INDEX = "index-D524qbhN.js"
HTML = "komodo-2.4.0.html"
DB_FILE = "dbgate-7.4.0.js"
DB_SHA = "a3df00058ceaa48482441d95199e9be95a27e7ed9b0c45a9cdbdb4a85c5b5f5c"
INPUTS = {
    HTML: "0088ef02a25d6711ae7f10e5418dcce38cd2f3108340f54d569dfa35666c3600",
    INDEX: "14605fe7dcec91c4eba2ffa4a1cab7a2e50b6803222563077e741897f1858041",
    "login-1ME_Op8w.js": "14ba8707093f94a018e182c6e26364e3077736cc2e087cfdf6b07c3184dbeca1",
    "editor-OA4Acj_s.js": "4cfbd649894367a4ec1995495cdfe65ecaafc07181dfd48b762b311c2624c5ee",
    "monaco-pFD_2l3G.js": "474a46aedff0786a64b33c4db9bc8eabf054058d032e7c5238f3d62ac7ac165d",
    "vs-D8vqpM4i.css": "12b1a42e148df1391f58586a4ef4263590d97315fd2f88067adc65e0855ed5b2",
}


def adapt(name, data):
    require(digest(data) == INPUTS[name], "Review Komodo asset before publishing: " + name)
    source = data.decode("utf-8")

    def edit(old, new, count=1):
        nonlocal source
        require(source.count(old) == count, "Komodo UI template drift: " + name)
        source = source.replace(old, new)

    if name == HTML:
        # The manifest references the domain root. Do not install a shared PWA.
        edit('    <link rel="manifest" href="/manifest.json" />\n', "")
        edit('href="/', 'href="/deploy/', 9)
        edit('src="/', 'src="/deploy/')
    elif name == INDEX:
        # React Router owns the path inside the prefix. The SDK uses this same
        # base for HTTP, login and WebSocket URLs. Vite preloads use xp().
        edit("(0,V.jsx)(_,{children:", "(0,V.jsx)(_,{basename:`/deploy`,children:")
        edit("aN=location.origin,", "aN=location.origin+`/deploy`,")
        edit("xp=function(e){return`/`+e}", "xp=function(e){return`/deploy/`+e}")
        edit("`/icons/", "`/deploy/icons/")
        edit("`/mogh-", "`/deploy/mogh-")
        edit("location.origin}/updates/", "location.origin}/deploy/updates/")
        edit("location.origin}/alerts/", "location.origin}/deploy/alerts/")
        # backto is a validated router path, never an arbitrary return origin.
        edit("e===`/login`||e===`/login/`", "e===`/deploy/login`||e===`/deploy/login/`", 2)
        edit("location.replace(Rs())", "location.replace(`/deploy`+Rs())")
        edit("location.assign(`/login?backto=${e}`)", "location.assign(`/deploy/`)")
        edit("encodeURIComponent(location.pathname+", "encodeURIComponent(location.pathname.slice(7)+")
        edit("backto:location.pathname+", "backto:location.pathname.slice(7)+")
        edit("location.origin+Gi()", "location.origin+`/deploy`+Gi()")
        # The SDK needs a current account ID for the UI, but never a real JWT.
        # Discard stale pre-SSO tokens. No browser storage is trusted for login.
        edit("var Li=Pi(),Ri,zi=!1;", """var Li=Pi(),Ri,zi=!1;
try{sessionStorage.removeItem(Ni);localStorage.removeItem(Ni)}catch{}
const tpuResponse=await fetch("/deploy/user",{cache:"no-store",redirect:"error"});
const tpuUser=tpuResponse.ok?await tpuResponse.json():null;
const tpuOperator=tpuUser?._id?.$oid;
const tpuTerminal=/^[0-9a-f]{24}$/.test(tpuUser?.tpu_terminal)?`/servers/${tpuUser.tpu_terminal}/terminal/host`:null;
if(!/^[0-9a-f]{24}$/.test(tpuOperator)){
 document.body.textContent=tpuResponse.status===401?"Сеанс истёк. Откройте /deploy/ заново.":"Komodo недоступен. Проверьте права оператора.";
 throw new Error("Komodo SSO unavailable")
}
const tpuMemory=Vi();tpuMemory.setItem(Ni,JSON.stringify({current:tpuOperator,tokens:[{user_id:tpuOperator,jwt:"tpu-sso"}]}));
""")
        edit("let e=Bi(t);return a=i(e)", "let e=tpuMemory;return a=i(e)")
        # Local account management, switching and token removal are not SSO operations.
        start = source.index("function Uf(){location.reload()}function Wf(")
        end = source.index("function Gf({userId:e,selected:t,useAccountInfo:", start)
        menu = source[start:end]
        require("`Switch accounts`" in menu and "`Log Out All`" in menu and len(menu) < 2500, "Unexpected account menu")
        edit(menu, """function Uf(){location.assign(`/oauth2/panel-exit`)}
function Wf({user:e}){return(0,V.jsx)(M,{variant:`subtle`,onClick:Uf,title:e?.username,
leftSection:(0,V.jsx)(ad,{size:`1rem`}),children:`Выйти из проекта`})}""")
        edit("{id:`Terminals`,label:`Terminals`,leftSection:(0,V.jsx)(q.Terminal,{size:`1.3rem`}),onClick:()=>n(`/terminals`)}",
             "...(tpuTerminal?[{id:`Terminals`,label:`Терминал dev`,leftSection:(0,V.jsx)(q.Terminal,{size:`1.3rem`}),"
             "onClick:()=>n(tpuTerminal)}]:[])")
        edit("Yf(`X`,()=>r(`/terminals`))", "Yf(`X`,()=>tpuTerminal&&r(tpuTerminal))")
        edit("(0,V.jsx)(SM,{label:`Terminals`,icon:(0,V.jsx)(q.Terminal,{size:`1rem`}),to:`/terminals`,...t})",
             "tpuTerminal&&(0,V.jsx)(SM,{label:`Терминал dev`,icon:(0,V.jsx)(q.Terminal,{size:`1rem`}),to:tpuTerminal,...t})")
        # No application key, credential inventory or account preferences on the web operator.
        edit("enabled:e&&!!n,staleTime:1/0,gcTime:1/0,retry:!1,refetchOnWindowFocus:!1,refetchOnReconnect:",
             "enabled:!1,staleTime:1/0,gcTime:1/0,retry:!1,refetchOnWindowFocus:!1,refetchOnReconnect:")
        edit("function VA({type:e,id:t}){let n=DA(`PushRecentlyViewed`,{onSuccess:mA()}).mutate,"
             "r=!!RA(e,t);return(0,R.useEffect)(()=>{r&&n({resource:{type:e,id:t}})},[r,n,e,t]),"
             "()=>n({resource:{type:e,id:t}})}", "function VA(){return()=>{}}")
        edit("function TS({server:e,builder:t}){let n=Q(`ListVariables`,{}).data??[],"
             "r=Q(`ListSecrets`,e?{target:{type:`Server`,id:e}}:t?{target:{type:`Builder`,id:t}}:{}).data??[];",
             "function TS(){let n=[],r=[];")
    elif name.startswith("login-"):
        edit("`/mogh-", "`/deploy/mogh-")
    elif name.startswith("editor-"):
        edit("`/assets/", "`/deploy/assets/", 6)
    elif name.startswith("monaco-"):
        edit("new URL(`/schema/", "new URL(`/deploy/schema/")
        edit("fetch(`/client/", "fetch(`/deploy/client/")
        edit("fetch(`/${t}`)", "fetch(`/deploy/${t}`)")
    elif name.endswith(".css"):
        edit("url(/assets/", "url(/deploy/assets/")
    else:
        raise ValueError("Unreviewed Komodo UI file")
    return source


def assets():
    require(os.geteuid() == 0, "Unexpected UI build user")
    service = "komodo-core-1"
    require(inspect(service, "{{.Image}}") == pin(komodo.IMGS[1]), "Unexpected Core image")
    client = http.client.HTTPConnection("127.0.0.1", 9120, timeout=5)
    try:
        result = {}
        for name in INPUTS:
            client.request("GET", "/" if name == HTML else "/assets/" + name)
            res = client.getresponse()
            require(res.status == 200 and not res.getheader("Content-Encoding"), "Missing local UI asset")
            result[name] = adapt(name, res.read(2 * 1024 * 1024))
        return result
    finally:
        client.close()


def database():
    """Use a public session marker. Do not import another app's storage or a pre-SSO token."""
    require(os.geteuid() == 0 and inspect("dev-backend-dbgate-1", "{{.Image}}") == pin("dbgate/dbgate:7.4.0"),
                "Unexpected DbGate image")
    host, port = "127.0.0.1", 8081
    client = http.client.HTTPConnection(host, int(port), timeout=8)
    try:
        client.request("GET", "/database/build/bundle.js")
        res = client.getresponse()
        data = res.read(8 * 1024 * 1024)
        require(res.status == 200 and digest(data) == DB_SHA, "Check the approved DbGate UI")
    finally:
        client.close()
    source = data.decode()
    begin = source.index("const appLocalStorage={")
    end = source.index(",LEGACY_LOCAL_STORAGE_PREFIXES=", begin)
    storage = source[begin:end]
    call = "const appStorageReady=migrateLegacyStorage();"
    # In local credentials mode the optional pre-login database list can be a
    # denial object. Never display any pre-login connection from such a reply.
    login = "g=yield apiCall(`storage/get-connections-for-login-page`,{amoid:e})"
    require(storage.count("localStorage.") == 5 and len(storage) < 600 and source.count(call) == 1
            and source.count(login) == 1,
            "Unexpected DbGate storage code")
    logout = ("await apiCall(`auth/logout-user`),appLocalStorage.removeItem(`accessToken`),"
              "e.logoutUrl?window.location.href=e.logoutUrl:internalRedirectTo(`/not-logged.html`)")
    require(source.count(logout) == 1 and source.count("internalRedirectTo(`/login.html`)") == 1,
            "Unexpected DbGate login paths")
    storage = storage.replace("localStorage.", "sessionStorage.").replace(
        "getItem(e){return sessionStorage.getItem", "getItem(e){return e===`accessToken`?`tpu-sso`:sessionStorage.getItem")
    require(storage.count("`tpu-sso`") == 1, "Unexpected DbGate token accessor")
    # The local DB view must neither sync a public cloud directory nor load
    # promotion data. Both calls are optional and are denied at the broker.
    api = "async function apiCall(e,t=void 0,n=void 0){"
    require(source.count(api) == 1 and all(source.count("`" + method + "`") == 1 for method in (
            "cloud/premium-promo-widget", "cloud/refresh-public-files", "query-history/read", "query-history/write")),
            "Unexpected DbGate cloud or history API")
    # A shared database account must not share operator SQL history. Remove
    # only this panel's legacy credentials from both storage locations.
    cleanup = ('for(const k of ["accessToken","adminAccessToken"]){appLocalStorage.removeItem(k);'
               'if(storagePrefix==="/database/")try{localStorage.removeItem(storagePrefix+k)}catch{}}'
               'const appStorageReady=Promise.resolve();')
    return (source[:begin] + storage +
            source[end:].replace(call, cleanup)
            .replace(api, api + "if(e===`cloud/refresh-public-files`||e===`cloud/premium-promo-widget`||"
                     "e===`query-history/write`)return null;if(e===`query-history/read`)return [];")
            .replace(login, "g=(v=>Array.isArray(v)?v:[])(" + login[2:] + ")")
            .replace("internalRedirectTo(`/login.html`)", "location.replace(`/database/`)")
            .replace(logout, "location.assign(`/oauth2/panel-exit`)"))
