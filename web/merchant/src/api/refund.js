import http from './http'

export const listRefunds = (params) => http.get('/api/merchant/refunds', { params })
export const agreeRefund = (refundNo) => http.post(`/api/merchant/refunds/${refundNo}/agree`)
export const rejectRefund = (refundNo, reason) => http.post(`/api/merchant/refunds/${refundNo}/reject`, { reason })
