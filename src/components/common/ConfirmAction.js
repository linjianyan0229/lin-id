import { ElMessageBox } from 'element-plus'
import { i18n } from '../../locales'
export async function confirmAction(message, options = {}) {
  const t = i18n.global.t
  const config = options || {}
  try {
    await ElMessageBox.confirm(message, config.title ?? t('admin.confirm'), {
      confirmButtonText: config.confirmText ?? t('common.submit'),
      cancelButtonText: t('common.cancel'),
      type: config.type ?? 'warning',
      closeOnClickModal: false,
      customClass: 'linyan-confirm-box',
      confirmButtonClass: 'ly-confirm-ok',
      cancelButtonClass: 'ly-confirm-cancel',
    })
    return true
  } catch {
    return false
  }
}
