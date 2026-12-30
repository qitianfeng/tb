export function formatMoney(cents) {
  const n = Number(cents || 0)
  const sign = n < 0 ? '-' : ''
  const abs = Math.abs(Math.trunc(n))
  const yuan = Math.floor(abs / 100)
  const fen = String(abs % 100).padStart(2, '0')
  return `${sign}¥${yuan}.${fen}`
}
