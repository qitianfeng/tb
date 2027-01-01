import http from './http'

export const listProducts = (params) => http.get('/api/merchant/products', { params })
export const getProduct = (spuId) => http.get(`/api/merchant/products/${spuId}`)
export const createProduct = (data) => http.post('/api/merchant/products', data)
export const updateProduct = (spuId, data) => http.put(`/api/merchant/products/${spuId}`, data)
export const onSale = (spuId) => http.post(`/api/merchant/products/${spuId}/on-sale`)
export const offSale = (spuId) => http.post(`/api/merchant/products/${spuId}/off-sale`)
export const categoryTree = () => http.get('/api/categories/tree')
export const categoryAttributes = (categoryId) => http.get(`/api/merchant/categories/${categoryId}/attributes`)
