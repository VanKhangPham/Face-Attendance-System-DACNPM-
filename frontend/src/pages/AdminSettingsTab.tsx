/**
 * AdminSettingsTab.tsx — Cài đặt chung (lưu trong CSDL, có hiệu lực ngay) và trạng thái dịch vụ.
 */

import { useEffect, useState, type FormEvent } from 'react'
import { getAiStatus, getHealth, getSettings, isApiError, saveSettings, type SystemSettings } from '../api'

export default function AdminSettingsTab() {
  const [saved, setSaved] = useState<SystemSettings | null>(null)
  const [late, setLate] = useState('')
  const [frames, setFrames] = useState('')
  const [saving, setSaving] = useState(false)
  const [message, setMessage] = useState<{ ok: boolean; text: string } | null>(null)

  const [checking, setChecking] = useState(true)
  const [databaseOk, setDatabaseOk] = useState(false)
  const [ai, setAi] = useState<{ online: boolean; threshold: number | null } | null>(null)

  function show(settings: SystemSettings) {
    setSaved(settings)
    setLate(String(settings.defaultLateMinutes))
    setFrames(String(settings.confirmFrames))
  }

  async function checkServices() {
    const [health, aiStatus] = await Promise.allSettled([getHealth(), getAiStatus()])
    setDatabaseOk(health.status === 'fulfilled')
    setAi(aiStatus.status === 'fulfilled' ? aiStatus.value : null)
    setChecking(false)
  }

  useEffect(() => {
    getSettings()
      .then(show)
      .catch((err) => setMessage({ ok: false, text: isApiError(err) ? err.message : 'Không tải được cài đặt' }))
    checkServices()
  }, [])

  async function handleSave(e: FormEvent) {
    e.preventDefault()
    setSaving(true)
    setMessage(null)
    try {
      show(await saveSettings({ defaultLateMinutes: Number(late), confirmFrames: Number(frames) }))
      setMessage({ ok: true, text: 'Đã lưu cài đặt.' })
    } catch (err) {
      setMessage({ ok: false, text: isApiError(err) ? err.message : 'Không lưu được cài đặt' })
    } finally {
      setSaving(false)
    }
  }

  const changed = saved !== null
    && (late !== String(saved.defaultLateMinutes) || frames !== String(saved.confirmFrames))

  return (
    <div className="admin-settings-grid">
      <form className="standard-table-card" onSubmit={handleSave}>
        <div className="admin-card-heading">
          <h3>Điểm danh</h3>
          <p>Áp dụng cho toàn hệ thống ngay sau khi lưu.</p>
        </div>
        <div className="admin-card-body">
          {message && (
            <div className={message.ok ? 'notice-success' : 'notice-error'} role="status">{message.text}</div>
          )}
          <div className="setting-field">
            <label htmlFor="setting-late">Tính đi muộn sau (phút)</label>
            <input
              id="setting-late" type="number" min={0} max={180} step={1} required className="full-width-input"
              value={late} disabled={!saved || saving} onChange={(e) => setLate(e.target.value)}
            />
            <small>Tính từ lúc mở phiên, từ 0 đến 180. Chỉ áp dụng cho phiên tạo mới.</small>
          </div>
          <div className="setting-field">
            <label htmlFor="setting-frames">Số khung hình xác nhận khuôn mặt</label>
            <input
              id="setting-frames" type="number" min={1} max={10} step={1} required className="full-width-input"
              value={frames} disabled={!saved || saving} onChange={(e) => setFrames(e.target.value)}
            />
            <small>Số lần liên tiếp phải nhận ra cùng một người, từ 1 đến 10. Càng cao càng ít nhầm nhưng chậm hơn.</small>
          </div>
          <button type="submit" className="btn-primary" disabled={!changed || saving}>
            {saving ? 'Đang lưu…' : 'Lưu cài đặt'}
          </button>
        </div>
      </form>

      <div className="standard-table-card">
        <div className="admin-card-heading">
          <h3>Trạng thái dịch vụ</h3>
          <p>Chỉ xem. Ngưỡng nhận diện được đặt khi khởi động AI Service.</p>
        </div>
        <div className="admin-card-body">
          <dl className="service-status-list">
            <dt>Backend và cơ sở dữ liệu</dt>
            <dd><StatusBadge checking={checking} ok={databaseOk} /></dd>
            <dt>AI Service</dt>
            <dd><StatusBadge checking={checking} ok={ai?.online ?? false} /></dd>
            <dt>Ngưỡng nhận diện (cosine)</dt>
            <dd>{checking ? '…' : ai?.threshold != null ? ai.threshold.toFixed(2) : 'Không rõ'}</dd>
          </dl>
          <button
            type="button" className="btn-secondary" disabled={checking}
            onClick={() => { setChecking(true); checkServices() }}
          >
            {checking ? 'Đang kiểm tra…' : 'Kiểm tra lại'}
          </button>
        </div>
      </div>
    </div>
  )
}

function StatusBadge({ checking, ok }: { checking: boolean; ok: boolean }) {
  if (checking) return <span className="status-badge-gray">Đang kiểm tra…</span>
  return ok
    ? <span className="status-badge-green">Hoạt động</span>
    : <span className="status-badge-red">Không phản hồi</span>
}
