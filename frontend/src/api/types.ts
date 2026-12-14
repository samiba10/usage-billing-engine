/** TS mirrors of the backend records the UI reads. */

export type Role = 'ADMIN' | 'VIEWER';

/** `GET /v1/me` */
export interface Me {
  username: string;
  role: Role;
}
