/// <reference types="vite-plugin-svgr/client" />

interface ImportMetaEnv {
  readonly VITE_REF_POST_LOGIN?: string
  readonly VITE_REF_GET_ME_DATA?: string
  readonly VITE_REF_POST_RELOGIN?: string
  readonly VITE_REF_POST_LOGOUT?: string
  readonly VITE_REF_GET_AUTH_STATUS?: string
  readonly VITE_REF_GET_USERS?: string
  readonly VITE_REF_GET_PROJECTS?: string
  readonly VITE_REF_ROLES?: string
  readonly VITE_API_LOGIN_URL?: string
  readonly VITE_API_AUTH_STATUS_URL?: string
  readonly VITE_API_RELOGIN_URL?: string
  readonly VITE_API_LOGOUT_URL?: string
  readonly VITE_API_ME_URL?: string
  readonly VITE_API_USERS_URL?: string
  readonly VITE_API_PROJECTS_URL?: string
  readonly VITE_API_TAGS_URL?: string
  readonly VITE_API_TAG_GROUPS_URL?: string
  readonly VITE_API_PROJECT_ROLES_URL?: string
  readonly VITE_API_COMPETENCIES_URL?: string
  readonly VITE_API_BASE_URL?: string
  readonly VITE_API_PARTNERS_URL?: string
  readonly VITE_API_CHECKPOINTS_URL?: string
  readonly VITE_API_SKILLS_URL?: string
  readonly VITE_API_PLATFORMS_URL?: string
  readonly VITE_PLATFORMS_URL?: string
  readonly VITE_API_COMPLAINTS_URL?: string
  readonly VITE_API_FILES_URL?: string
  readonly VITE_OAUTH_AUTHORIZE_URL?: string
  readonly VITE_TPU_OAUTH_CLIENT_ID?: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}
