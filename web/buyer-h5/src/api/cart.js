import http from './http'

export const getCart = () => http.get('/api/cart')
export const addCart = (data) => http.post('/api/cart', data)
export const updateCart = (id, data) => http.put(`/api/cart/${id}`, data)
export const deleteCart = (id) => http.delete(`/api/cart/${id}`)
export const selectCart = (data) => http.put('/api/cart/selection', data)
