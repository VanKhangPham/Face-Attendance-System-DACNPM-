/**
 * FaceRegistrationModal.tsx — Đăng ký khuôn mặt sinh viên.
 * Hai cách: chụp trực tiếp 20 ảnh bằng webcam, hoặc tải lên 1–25 ảnh PNG/JPG.
 *
 * Thiết kế 3 Cột + Dải Thumbnail bên dưới:
 * - Cột 1: Thông tin sinh viên (Avatar, Mã SV, Họ tên, Lớp)
 * - Cột 2: Thu thập ảnh khuôn mặt (Webcam Live + Khung Bounding Box AI)
 * - Cột 3: Tiến trình thu thập (Thanh tiến trình 20 ảnh + Hướng dẫn chụp)
 * - Hàng dưới: Dải ảnh mẫu thumbnail đã chụp
 */

import { useEffect, useRef, useState } from 'react'
import {
  isApiError,
  registerStudentFace,
  type FaceRegistrationImage,
  type Student,
} from '../api'

interface Props {
  student: Student
  classNameStr?: string
  alreadyRegistered?: boolean
  onClose: () => void
  onSuccess: () => void
}

const TOTAL_SAMPLES = 20
const MIN_CAMERA_SAMPLES = 15
const MAX_UPLOAD_IMAGES = 25
const MAX_UPLOAD_FILE_BYTES = 20 * 1024 * 1024
const MAX_UPLOAD_SIDE = 1280

/** Thu nhỏ và chuẩn hóa ảnh trước khi gửi, để 25 ảnh vẫn nằm trong giới hạn 20 MB của AI Service. */
async function fileToImage(file: File): Promise<FaceRegistrationImage> {
  const bitmap = await createImageBitmap(file)
  try {
    const scale = Math.min(1, MAX_UPLOAD_SIDE / Math.max(bitmap.width, bitmap.height))
    const canvas = document.createElement('canvas')
    canvas.width = Math.max(1, Math.round(bitmap.width * scale))
    canvas.height = Math.max(1, Math.round(bitmap.height * scale))
    const ctx = canvas.getContext('2d')
    if (!ctx) throw new Error('Canvas unavailable')
    // PNG trong suốt cần nền trắng, nếu không vùng trống sẽ thành đen.
    ctx.fillStyle = '#ffffff'
    ctx.fillRect(0, 0, canvas.width, canvas.height)
    ctx.drawImage(bitmap, 0, 0, canvas.width, canvas.height)
    return { contentType: 'image/jpeg', dataBase64: canvas.toDataURL('image/jpeg', 0.92).split(',')[1] }
  } finally {
    bitmap.close()
  }
}

function describeReason(raw: string): string {
  const msg = raw.toLowerCase()
  if (msg.includes('different people')) return 'Các ảnh có vẻ là của những người khác nhau. Hãy chỉ chọn ảnh của sinh viên này.'
  if (msg.includes('duplicate')) return 'Ảnh bị trùng lặp. Hãy dùng ảnh khác hoặc hơi đổi góc mặt.'
  if (msg.includes('exactly one face')) return 'Ảnh phải có đúng một khuôn mặt, thấy rõ mắt, mũi và miệng.'
  if (msg.includes('small')) return 'Khuôn mặt quá nhỏ. Hãy lại gần camera hoặc dùng ảnh chụp gần hơn.'
  if (msg.includes('edge')) return 'Khuôn mặt bị cắt ở mép ảnh. Hãy để cả khuôn mặt nằm trong ảnh.'
  if (msg.includes('dark')) return 'Khuôn mặt quá tối. Hãy thêm ánh sáng.'
  if (msg.includes('blur')) return 'Ảnh bị mờ. Hãy giữ yên hoặc dùng ảnh nét hơn.'
  if (msg.includes('pose')) return 'Khuôn mặt quay quá nghiêng. Hãy nhìn thẳng hơn.'
  if (msg.includes('landmarks')) return 'Không thấy rõ mắt, mũi và miệng trong ảnh.'
  return raw || 'Ảnh chưa đạt yêu cầu. Vui lòng thử lại.'
}

/** AI Service trả "Image 1: lý do | Image 3: lý do" cho ảnh tải lên. */
function describeUploadErrors(raw: string): string {
  return raw
    .split(' | ')
    .map((part) => {
      const match = /^Image (\d+): (.*)$/s.exec(part)
      return match ? `Ảnh ${match[1]}: ${describeReason(match[2])}` : describeReason(part)
    })
    .join('\n')
}

export default function FaceRegistrationModal({
  student,
  classNameStr = 'Chưa phân lớp',
  alreadyRegistered = false,
  onClose,
  onSuccess,
}: Props) {
  const videoRef = useRef<HTMLVideoElement | null>(null)
  const canvasRef = useRef<HTMLCanvasElement | null>(null)
  const streamRef = useRef<MediaStream | null>(null)

  const [mode, setMode] = useState<'camera' | 'upload'>('camera')
  const [readingFiles, setReadingFiles] = useState(false)
  const [capturing, setCapturing] = useState(false)
  const [consentConfirmed, setConsentConfirmed] = useState(false)
  const [captureTip, setCaptureTip] = useState('Đang sẵn sàng...')
  const [images, setImages] = useState<FaceRegistrationImage[]>([])
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [success, setSuccess] = useState(false)

  // Khởi động webcam
  useEffect(() => {
    if (mode !== 'camera') return
    let cancelled = false
    navigator.mediaDevices
      .getUserMedia({
        video: { width: { ideal: 640 }, height: { ideal: 480 }, facingMode: 'user' },
        audio: false,
      })
      .then((stream) => {
        if (cancelled) {
          stream.getTracks().forEach((t) => t.stop())
          return
        }
        streamRef.current = stream
        if (videoRef.current) {
          videoRef.current.srcObject = stream
          videoRef.current.play().catch(() => {})
        }
      })
      .catch((err) => {
        if (cancelled) return
        setError('Không thể mở camera: ' + (err.message || 'Bị từ chối quyền') + '. Bạn có thể chuyển sang "Tải ảnh lên".')
      })

    return () => {
      cancelled = true
      if (streamRef.current) {
        streamRef.current.getTracks().forEach((t) => t.stop())
        streamRef.current = null
      }
    }
  }, [mode])

  function switchMode(next: 'camera' | 'upload') {
    if (next === mode) return
    setImages([])
    setError(null)
    setMode(next)
  }

  async function handleFiles(files: File[]) {
    if (files.length === 0) return
    setError(null)
    setReadingFiles(true)
    const problems: string[] = []
    const next = [...images]
    for (const file of files) {
      if (next.length >= MAX_UPLOAD_IMAGES) {
        problems.push(`Chỉ nhận tối đa ${MAX_UPLOAD_IMAGES} ảnh.`)
        break
      }
      if (file.type !== 'image/png' && file.type !== 'image/jpeg') {
        problems.push(`${file.name}: chỉ nhận ảnh PNG hoặc JPG.`)
        continue
      }
      if (file.size > MAX_UPLOAD_FILE_BYTES) {
        problems.push(`${file.name}: ảnh lớn hơn 20 MB.`)
        continue
      }
      try {
        const image = await fileToImage(file)
        if (next.some((item) => item.dataBase64 === image.dataBase64)) {
          problems.push(`${file.name}: ảnh này đã được chọn.`)
        } else {
          next.push(image)
        }
      } catch {
        problems.push(`${file.name}: không đọc được ảnh.`)
      }
    }
    setImages(next)
    setReadingFiles(false)
    if (problems.length > 0) setError(problems.join('\n'))
  }

  // Bắt đầu chụp liên tục 20 ảnh mẫu (đảm bảo không trùng lặp hash)
  async function startCapture() {
    if (!consentConfirmed) {
      setError('Vui lòng xác nhận sự đồng ý của sinh viên trước khi thu thập ảnh khuôn mặt.')
      return
    }
    setError(null)
    setCapturing(true)
    setImages([])

    const collected: FaceRegistrationImage[] = []
    let attempts = 0
    const maxAttempts = 60

    while (collected.length < TOTAL_SAMPLES && attempts < maxAttempts) {
      attempts++
      if (!videoRef.current || !canvasRef.current) break

      const currentCount = collected.length + 1
      if (currentCount <= 5) {
        setCaptureTip('1/4: Nhìn thẳng trực diện vào camera')
      } else if (currentCount <= 10) {
        setCaptureTip('2/4: Hơi nghiêng nhẹ sang trái (mắt vẫn nhìn camera, không quay ngang)')
      } else if (currentCount <= 15) {
        setCaptureTip('3/4: Hơi nghiêng nhẹ sang phải (mắt vẫn nhìn camera, không quay ngang)')
      } else {
        setCaptureTip('4/4: Hơi ngẩng nhẹ hoặc mỉm cười')
      }

      const video = videoRef.current
      const canvas = canvasRef.current
      canvas.width = video.videoWidth || 640
      canvas.height = video.videoHeight || 480
      const ctx = canvas.getContext('2d')
      if (ctx) {
        ctx.drawImage(video, 0, 0, canvas.width, canvas.height)
        const dataUrl = canvas.toDataURL('image/jpeg', 0.82)
        const base64Data = dataUrl.split(',')[1]

        // Tránh trùng lặp hash dữ liệu (tránh lỗi duplicate image 422 từ AI)
        const isDuplicate = collected.some((img) => (img.dataBase64 === base64Data || img.data_base64 === base64Data))
        if (!isDuplicate && base64Data) {
          collected.push({
            contentType: 'image/jpeg',
            dataBase64: base64Data,
            content_type: 'image/jpeg',
            data_base64: base64Data,
          })
          setImages([...collected])
        }
      }
      await new Promise((r) => setTimeout(r, 320))
    }

    setCapturing(false)
  }

  // Gửi ảnh đăng ký lên Backend
  async function handleSubmit() {
    if (!consentConfirmed) {
      setError('Vui lòng xác nhận sự đồng ý của sinh viên trước khi gửi dữ liệu đăng ký.')
      return
    }
    if (images.length < minImages) return
    setError(null)
    setSubmitting(true)
    try {
      await registerStudentFace(student.id, consentConfirmed, images, mode)
      setSuccess(true)
      setTimeout(() => {
        onSuccess()
      }, 1500)
    } catch (err) {
      if (isApiError(err)) {
        if (err.status === 409) {
          setError('Sinh viên này đã có dữ liệu khuôn mặt trong hệ thống!')
        } else if (err.status === 422) {
          setError(mode === 'upload' ? describeUploadErrors(err.message) : describeReason(err.message))
        } else if (err.status === 502 || err.status === 504) {
          setError('Không kết nối được tới AI Service (cổng 8000). Vui lòng kiểm tra terminal Start-AiService.ps1!')
        } else {
          setError(`Lỗi máy chủ (${err.status}): ${err.message}`)
        }
      } else {
        const errorMsg = err instanceof Error ? err.message : String(err)
        setError(`Lỗi kết nối tới máy chủ (${errorMsg}). Vui lòng kiểm tra terminal Backend (Start-Backend.ps1) xem máy chủ đã chạy chưa!`)
      }
    } finally {
      setSubmitting(false)
    }
  }

  const minImages = mode === 'camera' ? MIN_CAMERA_SAMPLES : 1
  const busy = capturing || submitting || readingFiles || success

  const progressPercent = Math.min(100, Math.round((images.length / TOTAL_SAMPLES) * 100))

  return (
    <div className="modal-backdrop">
      <div className="face-registration-modal-card">
        {/* Header Modal */}
        <div className="face-reg-header">
          <div>
            <h2 className="face-reg-title">Đăng ký khuôn mặt sinh viên</h2>
            <div className="face-reg-breadcrumb">Sinh viên &gt; Đăng ký khuôn mặt</div>
          </div>
          <button className="face-reg-close-btn" onClick={onClose} disabled={capturing || submitting || success}>
            ✕
          </button>
        </div>

        <div className="face-mode-tabs">
          <button
            type="button"
            className={mode === 'camera' ? 'active' : ''}
            aria-pressed={mode === 'camera'}
            onClick={() => switchMode('camera')}
            disabled={busy}
          >
            Chụp trực tiếp
          </button>
          <button
            type="button"
            className={mode === 'upload' ? 'active' : ''}
            aria-pressed={mode === 'upload'}
            onClick={() => switchMode('upload')}
            disabled={busy}
          >
            Tải ảnh lên (PNG/JPG)
          </button>
        </div>

        {alreadyRegistered && !success && (
          <div className="face-replace-warning">
            Sinh viên này đã có dữ liệu khuôn mặt. Đăng ký lại sẽ thay thế toàn bộ dữ liệu cũ.
          </div>
        )}
        {error && <div className="notice-error" style={{ whiteSpace: 'pre-line' }}>{error}</div>}
        {success && (
          <div className="notice-success">
            Đăng ký khuôn mặt thành công! Đã tạo vector ArcFace trong hệ thống.
          </div>
        )}

        {/* 3 Cột chính */}
        <div className="face-reg-body-grid">
          {/* Cột 1: Thông tin sinh viên */}
          <div className="face-reg-col col-student-info">
            <h4 className="face-col-title">Thông tin sinh viên</h4>
            <div className="student-profile-center">
              <div className="student-avatar-large">
                {student.fullName.charAt(0).toUpperCase()}
              </div>
              <div className="student-detail-fields">
                <div className="detail-item">
                  <span className="detail-label">Mã SV:</span>
                  <strong className="detail-val">{student.studentCode}</strong>
                </div>
                <div className="detail-item">
                  <span className="detail-label">Họ tên:</span>
                  <strong className="detail-val">{student.fullName}</strong>
                </div>
                <div className="detail-item">
                  <span className="detail-label">Lớp:</span>
                  <span className="class-badge-pill">{classNameStr}</span>
                </div>
              </div>
            </div>
          </div>

          {/* Cột 2: Thu thập ảnh khuôn mặt (Camera) */}
          <div className="face-reg-col col-camera-feed">
            <h4 className="face-col-title">Thu thập ảnh khuôn mặt</h4>
            {mode === 'upload' ? (
              <label className="face-upload-zone">
                <input
                  type="file"
                  accept="image/png,image/jpeg"
                  multiple
                  disabled={busy || images.length >= MAX_UPLOAD_IMAGES}
                  onChange={(e) => {
                    const files = Array.from(e.target.files ?? [])
                    e.target.value = ''
                    handleFiles(files)
                  }}
                />
                <strong>{readingFiles ? 'Đang đọc ảnh...' : 'Bấm để chọn ảnh PNG hoặc JPG'}</strong>
                <span>Từ 1 đến {MAX_UPLOAD_IMAGES} ảnh, nên dùng 3–5 ảnh khác góc mặt</span>
              </label>
            ) : (
            <div className="face-camera-container">
              <video ref={videoRef} playsInline muted autoPlay className="face-video-elem" />
              <canvas ref={canvasRef} style={{ display: 'none' }} />

              {/* Bounding box AI nhận diện */}
              <div className="face-bounding-box-ai">
                <span className="face-box-corner top-left"></span>
                <span className="face-box-corner top-right"></span>
                <span className="face-box-corner btm-left"></span>
                <span className="face-box-corner btm-right"></span>
              </div>

              {capturing && (
                <div className="face-capturing-overlay">
                  <span className="face-capture-count">Đang chụp mẫu: {images.length} / {TOTAL_SAMPLES}</span>
                  <span className="face-tilt-hint">{captureTip}</span>
                </div>
              )}
            </div>
            )}

            <p className="face-camera-hint-text">
              💡 <strong>Lưu ý:</strong>{' '}
              {mode === 'camera'
                ? 'Vui lòng ngồi gần camera hơn sao cho khuôn mặt lấp đầy khung viền xanh.'
                : 'Mỗi ảnh chỉ có một khuôn mặt, nhìn thẳng, đủ sáng và rõ nét. Càng ít ảnh, nhận diện càng kém ổn định.'}
            </p>

            {/* Xác nhận sự đồng ý trước khi thu ảnh */}
            <label
              style={{
                display: 'flex',
                alignItems: 'flex-start',
                gap: '8px',
                fontSize: '13px',
                color: '#334155',
                background: '#f8fafc',
                border: '1px solid #cbd5e1',
                borderRadius: '8px',
                padding: '10px 12px',
                marginBottom: '12px',
                cursor: capturing || submitting ? 'not-allowed' : 'pointer',
              }}
            >
              <input
                type="checkbox"
                checked={consentConfirmed}
                disabled={busy}
                onChange={(e) => {
                  setConsentConfirmed(e.target.checked)
                  if (e.target.checked) setError(null)
                }}
                style={{ marginTop: '2px' }}
              />
              <span>
                Xác nhận sinh viên <strong>{student.studentCode}</strong> đã đồng ý cho phép thu thập ảnh khuôn mặt để trích xuất vector đặc trưng phục vụ điểm danh.
              </span>
            </label>

            {/* Nút hành động */}
            <div className="face-camera-actions">
              {mode === 'upload' ? (
                <>
                  <button
                    className="face-btn-capture btn-submit-samples"
                    onClick={handleSubmit}
                    disabled={!consentConfirmed || images.length === 0 || busy}
                    title={!consentConfirmed ? 'Vui lòng đánh dấu xác nhận sự đồng ý trước khi gửi ảnh' : undefined}
                  >
                    <span>{submitting ? 'Đang lưu vào ArcFace...' : `Gửi đăng ký (${images.length} ảnh)`}</span>
                  </button>
                  {images.length > 0 && (
                    <button className="face-btn-cancel" onClick={() => setImages([])} disabled={busy}>
                      Xóa hết ảnh
                    </button>
                  )}
                </>
              ) : images.length < MIN_CAMERA_SAMPLES || capturing ? (
                <button
                  className="face-btn-capture"
                  onClick={startCapture}
                  disabled={!consentConfirmed || capturing || submitting || success}
                  title={!consentConfirmed ? 'Vui lòng đánh dấu xác nhận sự đồng ý trước khi chụp ảnh' : undefined}
                >
                  <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2">
                    <path d="M23 19a2 2 0 0 1-2 2H3a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h4l2-3h6l2 3h4a2 2 0 0 1 2 2z" />
                    <circle cx="12" cy="13" r="4" />
                  </svg>
                  <span>{capturing ? 'Đang chụp liên tục...' : 'Chụp ảnh'}</span>
                </button>
              ) : (
                <>
                  <button
                    className="face-btn-capture btn-submit-samples"
                    onClick={handleSubmit}
                    disabled={!consentConfirmed || submitting || success}
                  >
                    <span>{submitting ? 'Đang lưu vào ArcFace...' : `Gửi đăng ký (${images.length} ảnh)`}</span>
                  </button>
                  <button
                    className="face-btn-cancel"
                    onClick={startCapture}
                    disabled={!consentConfirmed || capturing || submitting || success}
                  >
                    Chụp lại
                  </button>
                </>
              )}
              <button className="face-btn-cancel" onClick={onClose} disabled={capturing || submitting}>
                Hủy
              </button>
            </div>
          </div>

          {/* Cột 3: Tiến trình thu thập & Tiêu chuẩn */}
          <div className="face-reg-col col-progress-info">
            <h4 className="face-col-title">{mode === 'camera' ? 'Tiến trình thu thập' : 'Yêu cầu ảnh'}</h4>
            {mode === 'upload' ? (
              <ul className="face-upload-rules">
                <li>Đúng một khuôn mặt trong mỗi ảnh</li>
                <li>Tất cả ảnh là của cùng một sinh viên</li>
                <li>Thấy rõ mắt, mũi và miệng</li>
                <li>Mặt đủ lớn, không bị cắt ở mép</li>
                <li>Không tối, không mờ</li>
              </ul>
            ) : (
            <>
            <div className="progress-summary-box">
              <div className="progress-label-row">
                <span>Đã chụp:</span>
                <strong>{images.length} / {TOTAL_SAMPLES}</strong>
              </div>
              <div className="progress-bar-track">
                <div
                  className="progress-bar-fill"
                  style={{ width: `${progressPercent}%` }}
                ></div>
              </div>
              <span className="progress-percent-text">{progressPercent}%</span>
            </div>

            {/* Chỉ là hướng dẫn: chất lượng ảnh do AI Service kiểm tra khi gửi. */}
            <ul className="face-upload-rules">
              <li>Khuôn mặt nằm gọn trong khung viền xanh</li>
              <li>Đủ sáng, giữ yên để ảnh không mờ</li>
              <li>Đổi góc mặt theo hướng dẫn khi chụp</li>
              <li>Ảnh được kiểm tra chất lượng sau khi gửi</li>
            </ul>
            </>
            )}
          </div>
        </div>

        {/* Hàng dưới: Dải Thumbnail ảnh đã chụp */}
        <div className="face-thumbnails-strip">
          <div className="thumbnails-header">
            <span>{mode === 'camera' ? 'Ảnh đã chụp' : 'Ảnh đã chọn'} ({images.length})</span>
          </div>
          <div className="thumbnails-scroll-row">
            {images.length === 0 ? (
              <p className="no-thumbnails-hint">
                {mode === 'camera' ? 'Chưa có ảnh nào được chụp. Nhấn "Chụp ảnh" để bắt đầu.' : 'Chưa chọn ảnh nào.'}
              </p>
            ) : (
              images.map((img, idx) => (
                <div key={idx} className="thumb-sample-item">
                  <img
                    src={`data:image/jpeg;base64,${img.dataBase64}`}
                    alt={`Sample ${idx + 1}`}
                    className="thumb-sample-img"
                  />
                  <span className="thumb-idx">{idx + 1}</span>
                  {mode === 'upload' && (
                    <button
                      type="button"
                      className="thumb-remove-btn"
                      aria-label={`Bỏ ảnh ${idx + 1}`}
                      title="Bỏ ảnh này"
                      disabled={busy}
                      onClick={() => {
                        setImages(images.filter((_, i) => i !== idx))
                        setError(null)
                      }}
                    >
                      ✕
                    </button>
                  )}
                </div>
              ))
            )}
          </div>
        </div>
      </div>
    </div>
  )
}
