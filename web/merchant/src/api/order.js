import http from './http'

export const listOrders = (params) => http.get('/api/merchant/orders', { params })
export const getOrder = (orderNo) => http.get(`/api/merchant/orders/${orderNo}`)
export const shipOrder = (orderNo, data) => http.post(`/api/merchant/orders/${orderNo}/ship`, data)
export const getLogistics = (orderNo) => http.get(`/api/merchant/orders/${orderNo}/logistics`)
