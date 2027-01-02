import http from './http'

export const createOrder = (data, idemKey) => http.post('/api/orders', data, { headers: { 'Idempotency-Key': idemKey } })
export const listOrders = (params) => http.get('/api/orders', { params })
export const orderDetail = (orderNo) => http.get(`/api/orders/${orderNo}`)
export const confirmOrder = (orderNo) => http.post(`/api/orders/${orderNo}/confirm`)
export const orderLogistics = (orderNo) => http.get(`/api/orders/${orderNo}/logistics`)
export const applyRefund = (orderNo, data) => http.post(`/api/orders/${orderNo}/refunds`, data)
export const orderRefunds = (orderNo) => http.get(`/api/orders/${orderNo}/refunds`)
