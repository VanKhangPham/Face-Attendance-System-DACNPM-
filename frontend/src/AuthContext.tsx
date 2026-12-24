/**
 * AuthContext.tsx — Trạng thái đăng nhập toàn cục.
 *
 * Cung cấp:
 *   - user: UserProfile | null
 *   - isLoading: bool (đang kiểm tra token cũ khi tải trang)
 *   - signIn(username, password): Promise<void>
 *   - signOut(): void
 *
 * Không lưu mật khẩu. Không ghi token vào log hoặc console.
 */

import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useState,
  type ReactNode,
} from 'react'
import {
  AUTH_EXPIRED_EVENT,
  clearToken,
  getMe,
  login,
  refreshToken,
  saveToken,
  type UserProfile,
} from './api'

interface AuthState {
  user: UserProfile | null
  isLoading: boolean
  sessionExpired: boolean
  signIn: (username: string, password: string) => Promise<void>
  signOut: () => void
}

// Token sống 15 phút; làm mới mỗi 5 phút nên vẫn còn lượt thử lại nếu một lần bị lỗi mạng.
const REFRESH_INTERVAL_MS = 5 * 60 * 1000

const AuthContext = createContext<AuthState | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<UserProfile | null>(null)
  const [isLoading, setIsLoading] = useState(true)

  const [sessionExpired, setSessionExpired] = useState(false)

  useEffect(() => {
    function onExpired() {
      setUser(null)
      setSessionExpired(true)
    }
    window.addEventListener(AUTH_EXPIRED_EVENT, onExpired)
    return () => window.removeEventListener(AUTH_EXPIRED_EVENT, onExpired)
  }, [])

  useEffect(() => {
    if (!user) return
    const renew = () => {
      refreshToken().catch(() => {
        // 401 đã được xử lý qua AUTH_EXPIRED_EVENT; lỗi mạng sẽ thử lại ở lượt sau.
      })
    }
    renew()
    const timer = setInterval(renew, REFRESH_INTERVAL_MS)
    return () => clearInterval(timer)
  }, [user])

  // Khi tải trang: thử dùng lại token cũ trong sessionStorage
  useEffect(() => {
    getMe()
      .then(setUser)
      .catch(() => {
        // Token hết hạn hoặc không có — không phải lỗi cần hiển thị
        clearToken()
      })
      .finally(() => setIsLoading(false))
  }, [])

  const signIn = useCallback(async (username: string, password: string) => {
    const resp = await login(username, password)
    saveToken(resp.access_token)
    const profile = await getMe()
    setSessionExpired(false)
    setUser(profile)
  }, [])

  const signOut = useCallback(() => {
    clearToken()
    setSessionExpired(false)
    setUser(null)
  }, [])

  return (
    <AuthContext.Provider value={{ user, isLoading, sessionExpired, signIn, signOut }}>
      {children}
    </AuthContext.Provider>
  )
}

export function useAuth(): AuthState {
  const ctx = useContext(AuthContext)
  if (!ctx) throw new Error('useAuth must be used inside AuthProvider')
  return ctx
}
