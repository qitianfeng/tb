import http from './http'

export const listMessages = (params) => http.get('/api/messages', { params })
export const unreadCount = () => http.get('/api/messages/unread-count')
export const readMessage = (id) => http.post(`/api/messages/${id}/read`)
