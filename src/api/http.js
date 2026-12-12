import axios from 'axios'
export const http = axios.create({ baseURL: '/api/v1', timeout: 15000, withCredentials: true })
let csrf
export async function refreshCsrf() {
  csrf = (await http.get('/auth/csrf')).data
  return csrf
}
http.interceptors.request.use(async (config) => {
  if (!['get', 'head', 'options'].includes(config.method)) {
    if (!csrf) await refreshCsrf()
    config.headers[csrf.headerName] = csrf.token
  }
  return config
})
http.interceptors.response.use(
  (r) => r,
  (error) => {
    if (error.response?.status === 401 && !error.config.url.endsWith('/auth/login'))
      window.dispatchEvent(new Event('session-expired'))
    if (error.response?.data?.code === 'CSRF_INVALID') csrf = null
    return Promise.reject(error)
  },
)
export function errorCode(error) {
  return error.response?.data?.code || 'NETWORK_ERROR'
}
