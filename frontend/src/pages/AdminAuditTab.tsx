/**
 * AdminAuditTab.tsx — Nhật ký hoạt động: ai đã làm gì, khi nào (mới nhất trước).
 */

import { useEffect, useState } from 'react'
import { getAuditLogs, isApiError, type AuditEntry } from '../api'

const PAGE_SIZE = 20

const ACTIONS: Record<string, string> = {
  LOGIN: 'Đăng nhập',
  LOGIN_FAILED: 'Đăng nhập thất bại',
  USER_CREATE: 'Tạo tài khoản',
  SETTINGS_UPDATE: 'Đổi cài đặt',
  STUDENT_CREATE: 'Thêm sinh viên',
  STUDENT_UPDATE: 'Sửa sinh viên',
  STUDENT_DELETE: 'Xóa sinh viên',
  FACE_REGISTER: 'Đăng ký khuôn mặt',
  FACE_DELETE: 'Xóa khuôn mặt',
  CLASS_CREATE: 'Tạo lớp',
  CLASS_UPDATE: 'Sửa lớp',
  CLASS_DELETE: 'Xóa lớp',
  TEACHER_ASSIGN: 'Phân công giảng viên',
  TEACHER_UNASSIGN: 'Bỏ phân công giảng viên',
  ENROLL: 'Thêm sinh viên vào lớp',
  UNENROLL: 'Bỏ sinh viên khỏi lớp',
  SESSION_CREATE: 'Mở phiên điểm danh',
  SESSION_CLOSE: 'Đóng phiên điểm danh',
  SESSION_REOPEN: 'Mở lại phiên',
  ATTENDANCE_MANUAL: 'Điểm danh thủ công / sửa',
  ATTENDANCE_UNDO: 'Hủy điểm danh',
}

const NO_FILTERS = { username: '', action: '', from: '', to: '' }

export default function AdminAuditTab() {
  const [filters, setFilters] = useState(NO_FILTERS)
  const [page, setPage] = useState(0)
  const [entries, setEntries] = useState<AuditEntry[]>([])
  const [total, setTotal] = useState(0)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [reloadKey, setReloadKey] = useState(0)

  useEffect(() => {
    let current = true
    // Chờ ngừng gõ rồi mới tải; phản hồi của bộ lọc cũ bị bỏ qua.
    const timer = setTimeout(() => {
      setLoading(true)
      getAuditLogs(page, PAGE_SIZE, filters)
        .then((res) => {
          if (!current) return
          setEntries(res.items)
          setTotal(res.totalElements)
          setError(null)
        })
        .catch((err) => { if (current) setError(isApiError(err) ? err.message : 'Không tải được nhật ký') })
        .finally(() => { if (current) setLoading(false) })
    }, 250)
    return () => {
      current = false
      clearTimeout(timer)
    }
  }, [filters, page, reloadKey])

  function update(change: Partial<typeof NO_FILTERS>) {
    setFilters((prev) => ({ ...prev, ...change }))
    setPage(0)
  }

  const totalPages = Math.max(1, Math.ceil(total / PAGE_SIZE))
  const filtered = Object.values(filters).some(Boolean)

  return (
    <>
      <div className="table-filter-toolbar admin-audit-toolbar">
        <div className="filter-dropdowns">
          <input
            type="search" className="filter-date-input" placeholder="Tên đăng nhập" aria-label="Lọc theo tên đăng nhập"
            value={filters.username} onChange={(e) => update({ username: e.target.value })}
          />
          <select
            className="filter-select" aria-label="Lọc theo hành động"
            value={filters.action} onChange={(e) => update({ action: e.target.value })}
          >
            <option value="">Tất cả hành động</option>
            {Object.entries(ACTIONS).map(([code, label]) => <option key={code} value={code}>{label}</option>)}
          </select>
          <label className="filter-group-inline">
            Từ
            <input
              type="date" className="filter-date-input" max={filters.to || undefined}
              value={filters.from} onChange={(e) => update({ from: e.target.value })}
            />
          </label>
          <label className="filter-group-inline">
            Đến
            <input
              type="date" className="filter-date-input" min={filters.from || undefined}
              value={filters.to} onChange={(e) => update({ to: e.target.value })}
            />
          </label>
          {filtered && (
            <button type="button" className="btn-secondary" onClick={() => update(NO_FILTERS)}>Xóa lọc</button>
          )}
        </div>
        <button type="button" className="btn-secondary" disabled={loading} onClick={() => setReloadKey((k) => k + 1)}>
          Tải lại
        </button>
      </div>

      {error && <div className="notice-error" role="alert">{error}</div>}

      <div className="standard-table-card">
        <table className="standard-data-table">
          <thead>
            <tr>
              <th style={{ width: '170px' }}>Thời gian</th>
              <th style={{ width: '150px' }}>Người thực hiện</th>
              <th style={{ width: '210px' }}>Hành động</th>
              <th>Chi tiết</th>
            </tr>
          </thead>
          <tbody>
            {entries.length === 0 && (
              <tr>
                <td colSpan={4} className="admin-empty-cell">
                  {loading ? 'Đang tải…' : error ? 'Không có dữ liệu.' : filtered ? 'Không có hoạt động nào khớp bộ lọc.' : 'Chưa có hoạt động nào được ghi.'}
                </td>
              </tr>
            )}
            {entries.map((entry) => (
              <tr key={entry.id}>
                <td>{new Date(entry.createdAt).toLocaleString('vi-VN')}</td>
                <td><strong className="code-badge-text">{entry.username}</strong></td>
                <td>
                  <span className={entry.action === 'LOGIN_FAILED' ? 'status-badge-red' : 'status-badge-gray'}>
                    {ACTIONS[entry.action] ?? entry.action}
                  </span>
                </td>
                <td className="audit-detail-cell">{entry.detail || '-'}</td>
              </tr>
            ))}
          </tbody>
        </table>
        <div className="table-pagination-footer">
          <span className="pagination-info">
            {total} hoạt động · Trang {page + 1}/{totalPages}. Lượt điểm danh bằng camera xem tại Thống kê.
          </span>
          <div className="pagination-pages">
            <button className="page-btn" aria-label="Trang trước" disabled={page === 0} onClick={() => setPage(page - 1)}>&lt;</button>
            <button className="page-btn" aria-label="Trang sau" disabled={page + 1 >= totalPages} onClick={() => setPage(page + 1)}>&gt;</button>
          </div>
        </div>
      </div>
    </>
  )
}
