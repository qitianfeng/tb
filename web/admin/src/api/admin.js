import http from './http'

export const listCategories = (params) => http.get('/api/admin/categories', { params })
export const createCategory = (data) => http.post('/api/admin/categories', data)
export const updateCategory = (id, data) => http.put(`/api/admin/categories/${id}`, data)
export const categoryStatus = (id, enabled) => http.post(`/api/admin/categories/${id}/status`, { enabled })
export const deleteCategory = (id) => http.delete(`/api/admin/categories/${id}`)

export const listAttributes = (categoryId) => http.get(`/api/admin/categories/${categoryId}/attributes`)
export const createAttribute = (categoryId, data) => http.post(`/api/admin/categories/${categoryId}/attributes`, data)
export const deleteAttribute = (categoryId, attrId) => http.delete(`/api/admin/categories/${categoryId}/attributes/${attrId}`)

export const listShops = (params) => http.get('/api/admin/shops', { params })
export const shopDetail = (id) => http.get(`/api/admin/shops/${id}`)
export const auditShop = (id, data) => http.post(`/api/admin/shops/${id}/audit`, data)

export const listRefunds = (params) => http.get('/api/admin/refunds', { params })
export const arbitrateRefund = (refundNo, data) => http.post(`/api/admin/refunds/${refundNo}/arbitrate`, data)

export const listAuditLogs = (params) => http.get('/api/admin/audit-logs', { params })
export const dashboardSummary = () => http.get('/api/admin/dashboard/summary')
