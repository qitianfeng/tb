import http from './http'

export const categoryTree = () => http.get('/api/categories/tree')
export const searchProducts = (params) => http.get('/api/products/search', { params })
export const productDetail = (spuId) => http.get(`/api/products/${spuId}`)
export const productSku = (spuId, specs) => http.get(`/api/products/${spuId}/skus`, { params: { specs } })
