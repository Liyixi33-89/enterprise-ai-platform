/**
 * 认证状态（Zustand）。
 *
 * 安全约束（AI-RULE-FE-005 / API契约 §1）：
 * - accessToken **只存内存**，绝不写入 localStorage / sessionStorage / URL；
 * - 刷新页面即丢失令牌需重新登录；
 * - 身份变化（登录/登出）时清理所有与身份相关的状态。
 *
 * 设计依据：ARCH-004 §6/§8；`.ai/rules/04-frontend.md` AI-RULE-FE-005。
 */
import { create } from 'zustand';
import { requestData, setAccessToken } from '@/services/api-client';

export interface AuthUser {
  readonly userId: string;
  readonly tenantId: string;
  readonly roles: readonly string[];
  readonly permissions: readonly string[];
  readonly authEpoch: number;
  readonly authorizationEpoch: number;
}

export interface LoginResponse {
  readonly accessToken: string;
  readonly refreshToken: string;
  readonly expiresIn: number;
  readonly user: AuthUser;
}

interface AuthState {
  readonly user: AuthUser | null;
  readonly token: string | null;
  readonly loading: boolean;
  login: (username: string, password: string, tenantId?: string) => Promise<void>;
  fetchMe: () => Promise<void>;
  logout: () => void;
  /** 是否拥有某动作权限（仅用于 UI 提示；服务端仍会校验，前端隐藏按钮不等于授权）。 */
  can: (permission: string) => boolean;
}

export const useAuthStore = create<AuthState>((set, get) => ({
  user: null,
  token: null,
  loading: false,

  async login(username, password, tenantId) {
    set({ loading: true });
    try {
      const body: Record<string, string> = { username, password };
      if (tenantId && tenantId.trim()) {
        body.tenantId = tenantId.trim();
      }
      const data = await requestData<LoginResponse>('/auth/login', { method: 'POST', body });
      setAccessToken(data.accessToken);
      set({ token: data.accessToken, user: data.user, loading: false });
    } catch (cause) {
      setAccessToken(null);
      set({ token: null, user: null, loading: false });
      throw cause;
    }
  },

  async fetchMe() {
    const data = await requestData<AuthUser>('/auth/me');
    set({ user: data });
  },

  logout() {
    setAccessToken(null);
    set({ token: null, user: null });
  },

  can(permission) {
    const user = get().user;
    return user !== null && user.permissions.includes(permission);
  },
}));