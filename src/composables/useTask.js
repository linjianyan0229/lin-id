import { ref } from 'vue'
import { errorCode } from '../api/http'
export function useTask() {
  const busy = ref(false),
    error = ref(''),
    success = ref('')
  async function run(action, message = '') {
    if (busy.value) return
    busy.value = true
    error.value = ''
    success.value = ''
    try {
      const value = await action()
      success.value = message
      return value
    } catch (e) {
      if (e.code !== 'ERR_CANCELED') error.value = errorCode(e)
      return undefined
    } finally {
      busy.value = false
    }
  }
  return { busy, error, success, run }
}
