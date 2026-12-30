import http from './http'

export const applyShop = (data) => http.post('/api/merchant/shops', data)
export const myShop = () => http.get('/api/merchant/shops/mine')
export const resubmitShop = (data) => http.put('/api/merchant/shops/mine', data)
export const updateShipping = (shippingFee) => http.put('/api/merchant/shops/mine/shipping', { shippingFee })
