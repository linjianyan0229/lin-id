import { defineStore } from 'pinia'
import { ref } from 'vue'
import { http, refreshCsrf } from '../api/http'
export const useAuth = defineStore('auth', () => {
  const user = ref(null)
  async function load() {
    try {
      user.value = (await http.get('/auth/me')).data
    } catch (e) {
      if (e.response?.status !== 401) throw e
      user.value = null
    }
    return user.value
  }
  async function login(email, password, turnstileToken = '') {
    const form = new URLSearchParams({ email, password })
    if (turnstileToken) form.append('turnstileToken', turnstileToken)
    const { data } = await http.post('/auth/login', form)
    await refreshCsrf()
    await load()
    return data.next
  }
  async function logout() {
    await http.post('/auth/logout')
    user.value = null
    await refreshCsrf()
  }
  return { user, load, login, logout }
})
