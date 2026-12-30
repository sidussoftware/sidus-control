import type { Language } from '../i18n'

/** The bodies of the API, as the backend sends them. */

export interface Me {
  username: string
  language: Language
}

export interface SetupStatus {
  required: boolean
}

export interface NewSecret {
  secret: string
  otpauthUri: string
}
