/**
 * AdminRolesTab.tsx — Vai trò & Phân quyền.
 * Bảng quyền phản ánh SecurityConfig + ClassAccess ở backend (cố định, chỉ xem);
 * phần phân công lớp quyết định giảng viên được truy cập lớp nào.
 */

import { useEffect, useState } from 'react'
import {
  assignTeacher,
  getAllClasses,
  getClassTeachers,
  isApiError,
  unassignTeacher,
  type SchoolClass,
  type TeacherAccount,
} from '../api'

type Level = 'full' | 'assigned' | 'view' | 'none'

const LEVELS: Record<Level, { label: string; className: string }> = {
  full: { label: 'Toàn quyền', className: 'status-badge-green' },
  assigned: { label: 'Lớp được phân công', className: 'status-badge-amber' },
  view: { label: 'Chỉ xem', className: 'status-badge-gray' },
  none: { label: 'Không', className: 'status-badge-red' },
}

const PERMISSIONS: { name: string; teacher: Level; admin?: Level }[] = [
  { name: 'Mở, đóng phiên và điểm danh', teacher: 'assigned', admin: 'view' },
  { name: 'Xem báo cáo chuyên cần', teacher: 'assigned' },
  { name: 'Sửa lớp, thêm hoặc bỏ sinh viên trong lớp', teacher: 'assigned' },
  { name: 'Tạo lớp học mới', teacher: 'full' },
  { name: 'Hồ sơ sinh viên', teacher: 'view' },
  { name: 'Đăng ký, xóa dữ liệu khuôn mặt', teacher: 'none' },
  { name: 'Phân công giảng viên cho lớp', teacher: 'none' },
  { name: 'Tài khoản, cài đặt chung, nhật ký', teacher: 'none' },
]

function LevelBadge({ level }: { level: Level }) {
  return <span className={LEVELS[level].className}>{LEVELS[level].label}</span>
}

export default function AdminRolesTab({ teachers }: { teachers: TeacherAccount[] }) {
  const [classes, setClasses] = useState<SchoolClass[]>([])
  /** classId → id các giảng viên được phân công */
  const [assigned, setAssigned] = useState<Record<number, number[]>>({})
  const [loading, setLoading] = useState(true)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    getAllClasses()
      .then(async (list) => {
        const pairs = await Promise.all(
          list.map(async (c) => [c.id, (await getClassTeachers(c.id)).map((t) => t.id)] as const),
        )
        setClasses(list)
        setAssigned(Object.fromEntries(pairs))
      })
      .catch((err) => setError(isApiError(err) ? err.message : 'Không tải được phân công lớp'))
      .finally(() => setLoading(false))
  }, [])

  async function change(classId: number, teacherId: number, add: boolean) {
    setError(null)
    setBusy(true)
    try {
      await (add ? assignTeacher : unassignTeacher)(classId, teacherId)
      setAssigned((prev) => {
        const others = (prev[classId] ?? []).filter((id) => id !== teacherId)
        return { ...prev, [classId]: add ? [...others, teacherId] : others }
      })
    } catch (err) {
      setError(isApiError(err) ? err.message : 'Không thể cập nhật phân công')
    } finally {
      setBusy(false)
    }
  }

  return (
    <>
      {error && <div className="notice-error" role="alert">{error}</div>}

      <div className="standard-table-card">
        <div className="admin-card-heading">
          <h3>Quyền theo vai trò</h3>
          <p>Hệ thống có hai vai trò cố định. Quyền của từng vai trò không chỉnh được tại đây.</p>
        </div>
        <table className="standard-data-table">
          <thead>
            <tr>
              <th>Chức năng</th>
              <th style={{ width: '200px' }}>Quản trị viên</th>
              <th style={{ width: '200px' }}>Giảng viên</th>
            </tr>
          </thead>
          <tbody>
            {PERMISSIONS.map((p) => (
              <tr key={p.name}>
                <td>{p.name}</td>
                <td><LevelBadge level={p.admin ?? 'full'} /></td>
                <td><LevelBadge level={p.teacher} /></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      <div className="standard-table-card">
        <div className="admin-card-heading">
          <h3>Lớp được phân công</h3>
          <p>Giảng viên chỉ điểm danh và xem báo cáo của các lớp trong danh sách này.</p>
        </div>
        <table className="standard-data-table">
          <thead>
            <tr>
              <th style={{ width: '180px' }}>Giảng viên</th>
              <th>Lớp</th>
              <th style={{ width: '220px' }}>Thêm lớp</th>
            </tr>
          </thead>
          <tbody>
            {teachers.length === 0 && (
              <tr><td colSpan={3} className="admin-empty-cell">Chưa có tài khoản giảng viên nào.</td></tr>
            )}
            {teachers.map((t) => {
              const own = classes.filter((c) => assigned[c.id]?.includes(t.id))
              const rest = classes.filter((c) => !assigned[c.id]?.includes(t.id))
              return (
                <tr key={t.id}>
                  <td><strong className="code-badge-text">{t.username}</strong></td>
                  <td>
                    <div className="class-chip-list">
                      {loading ? 'Đang tải…' : own.length === 0 && 'Chưa phân công'}
                      {own.map((c) => (
                        <span key={c.id} className="class-chip" title={c.name}>
                          {c.classCode} — {c.name}
                          <button
                            type="button"
                            aria-label={`Bỏ ${t.username} khỏi lớp ${c.classCode} - ${c.name}`}
                            disabled={busy}
                            onClick={() => {
                              if (window.confirm(`Bỏ phân công ${t.username} khỏi lớp ${c.classCode} - ${c.name}? Giảng viên sẽ không còn truy cập được lớp này.`)) {
                                change(c.id, t.id, false)
                              }
                            }}
                          >
                            ✕
                          </button>
                        </span>
                      ))}
                    </div>
                  </td>
                  <td>
                    <select
                      className="filter-select"
                      aria-label={`Thêm lớp cho ${t.username}`}
                      value=""
                      disabled={busy || loading || rest.length === 0}
                      onChange={(e) => change(Number(e.target.value), t.id, true)}
                    >
                      <option value="">{rest.length === 0 && !loading ? 'Không còn lớp để thêm' : 'Chọn lớp…'}</option>
                      {rest.map((c) => <option key={c.id} value={c.id}>{c.classCode} — {c.name}</option>)}
                    </select>
                  </td>
                </tr>
              )
            })}
          </tbody>
        </table>
      </div>
    </>
  )
}
