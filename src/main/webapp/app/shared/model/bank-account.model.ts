import { IUser } from 'app/shared/model/user.model';

export interface IBankAccount {
  id?: number;
  name?: string;
  balance?: number;
  // Optimistic locking version from the server; sent back unchanged on update so a stale edit gets 409 Conflict.
  version?: number;
  user?: IUser | null;
}

export const defaultValue: Readonly<IBankAccount> = {};
