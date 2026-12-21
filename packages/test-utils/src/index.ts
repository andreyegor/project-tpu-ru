import axios, { AxiosError, type AxiosAdapter, type AxiosInstance } from 'axios'

export * from './fixtures'

type Request = {
  key: string
  body: unknown
  params: Record<string, unknown>
  url: string
  withCredentials?: boolean
}

export type Routes = Record<string, object | string | number | boolean | null | ((req: Request) => unknown)>

class Failure {
  readonly status: number
  readonly data: unknown

  constructor(status: number, data: unknown) {
    this.status = status
    this.data = data
  }
}

export const failure = (status: number, data: unknown = { msg: 'Ошибка сервера' }) =>
  new Failure(status, data)

/** Replace the transport only. Keep the app's serializers and interceptors active. */
export function mockApi(api: AxiosInstance, routes: Routes) {
  const calls: Request[] = []
  const unexpected: string[] = []
  const original = api.defaults.adapter
  const globalAdapter = axios.defaults.adapter
  const adapter: AxiosAdapter = async config => {
    const path = config.url ?? ''
    const relative = api.defaults.baseURL && path.startsWith(api.defaults.baseURL)
      ? path.slice(api.defaults.baseURL.length)
      : path
    const key = `${config.method?.toUpperCase()} ${relative}`
    const request: Request = {
      key,
      url: api.getUri(config),
      withCredentials: config.withCredentials,
      params: config.params ?? {},
      body: typeof config.data === 'string' && config.headers.getContentType()?.toString().includes('json')
        ? JSON.parse(config.data)
        : config.data
    }
    calls.push(request)
    if (!Object.hasOwn(routes, key)) {
      unexpected.push(key)
      throw new Error(`Unexpected request: ${key}`)
    }
    const route = routes[key]
    const reply = typeof route === 'function' ? await route(request) : route
    const base = { config, headers: {}, statusText: '' }
    if (reply instanceof Failure) {
      throw new AxiosError(`HTTP ${reply.status}`, undefined, config, undefined, {
        ...base, status: reply.status, data: reply.data
      })
    }
    return { ...base, status: 200, data: reply }
  }

  api.defaults.adapter = adapter
  // The token refresh uses the global Axios client.
  axios.defaults.adapter = adapter
  return {
    routes,
    calls,
    requests: (key: string) => calls.filter(c => c.key === key),
    restore() {
      api.defaults.adapter = original
      axios.defaults.adapter = globalAdapter
      if (unexpected.length) throw new Error(`Unexpected requests: ${unexpected.join(', ')}`)
    }
  }
}
