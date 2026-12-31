/**
 * 认证状态（Zustand）。
 *
 * 安全约束（AI-RULE-FE-005 / API契约 §1）：
 * - accessToken **只存内存**，绝不写入 localStorage / sessionStorage / URL；
 * - 刷新页面即丢失令牌需重新登录；
 * - 身份变化（登录/登出/租户切换/权限 epoch 变化）时清理全部与服务端相关的状态。
 *
 * 设计依据：ARCH-004 §6/§8；`.ai/rules/04-frontend.md` AI-RULE-FE-005。
 */
import { create } from 'zustand';
import { invalidateIdentity, requestData, setAccessToken } from '@/services/api-client';
import { clearServerCache } from '@/app/query-client';
import { clearSessionTempState } from '@/stores/session-cleanup';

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
  /** 权限上下文失效（6 步清理，ARCH-004 §6.5）：撤权/epoch 变化/会话失效时调用。 */
  invalidateSession: () => void;
  /** 是否拥有某动作权限（仅用于 UI 提示；服务端仍会校验，前端隐藏按钮不等于授权）。 */
  can: (permission: string) => boolean;
}

/** 身份上下文变化时的统一清理（ARCH-004 §6.3/§6.5：缓存 + 临时状态 + 在途响应）。 */
function purgeIdentityContext(): void {
  // 1) 作废在途响应（旧身份迟到响应一律丢弃）
  invalidateIdentity();
  // 2) 清理 TanStack Query 缓存
  clearServerCache();
  // 3) 清理 Zustand 临时状态与编辑器草稿
  clearSessionTempState();
  // 4) 停止 SSE 订阅（由订阅方注册的清理钩子执行）
  // 5) 清理令牌
  setAccessToken(null);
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
      // 新身份建立前清理上一个身份可能残留的缓存
      purgeIdentityContext();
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
    const previous = get().user;
    set({ user: data });
    // 权限 epoch 变化 → 必须清理缓存，避免继续展示已失去授权的数据
    if (
      previous !== null &&
      (previous.authorizationEpoch !== data.authorizationEpoch ||
        previous.authEpoch !== data.authEpoch ||
        previous.tenantId !== data.tenantId)
    ) {
      clearServerCache();
      clearSessionTempState();
    }
  },

  logout() {
    purgeIdentityContext();
    set({ token: null, user: null });
  },

  invalidateSession() {
    purgeIdentityContext();
    set({ token: null, user: null });
  },

  can(permission) {
    const user = get().user;
    return user !== null && user.permissions.includes(permission);
  },
}));