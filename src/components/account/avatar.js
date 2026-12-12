// Keep the original when it is already small and square, or canvas export is unavailable.
export async function prepareAvatar(file) {
  if (file.size > 5 * 1024 * 1024) throw new Error('AVATAR_TOO_LARGE')
  if (!['image/png', 'image/jpeg', 'image/webp'].includes(file.type)) throw new Error('AVATAR_INVALID')
  const image = await createImageBitmap(file)
  try {
    const { width, height } = image
    const side = Math.min(width, height)
    if (side < 16 || Math.max(width, height) > 4096) throw new Error('AVATAR_INVALID')
    if (width === height && side <= 512) return file
    const canvas = document.createElement('canvas')
    canvas.width = canvas.height = Math.min(512, side)
    const context = canvas.getContext('2d')
    if (!context || !canvas.toBlob) return file
    context.imageSmoothingQuality = 'high'
    context.drawImage(
      image,
      (width - side) / 2,
      (height - side) / 2,
      side,
      side,
      0,
      0,
      canvas.width,
      canvas.height,
    )
    const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/png')).catch(() => null)
    return blob ? new File([blob], 'avatar.png', { type: blob.type }) : file
  } finally {
    image.close()
  }
}
