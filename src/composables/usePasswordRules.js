import { computed, toValue } from 'vue'

// The server counts UTF-16 characters and applies bcrypt's UTF-8 byte limit.
export function usePasswordRules(password) {
  const chars = computed(() => toValue(password).length)
  const bytes = computed(() => new TextEncoder().encode(toValue(password)).length)
  const enoughChars = computed(() => chars.value >= 12)
  const withinBytes = computed(() => bytes.value <= 72)
  const valid = computed(() => enoughChars.value && withinBytes.value)
  const progress = computed(() => Math.min(100, Math.round((chars.value / 12) * 100)))
  return { chars, bytes, enoughChars, withinBytes, valid, progress }
}
