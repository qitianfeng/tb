import http from './http'

export const createPayment = (orderNo) => http.post(`/api/orders/${orderNo}/payments`, {})
export const getPayment = (paymentNo) => http.get(`/api/payments/${paymentNo}`)
export const sandboxInfo = (paymentNo) => http.get(`/api/payments/${paymentNo}/sandbox`)
export const sandboxPay = (paymentNo, result) => http.post(`/api/payments/${paymentNo}/sandbox/pay`, { result })
