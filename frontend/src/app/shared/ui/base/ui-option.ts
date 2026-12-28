/** Option shape accepted by select, multiselect and radio-group. Plain strings are normalised. */
export interface UiOption<T = any> {
  label: string;
  value: T;
  disabled?: boolean;
  hint?: string;
}

export type UiOptionsInput<T = any> = readonly (UiOption<T> | string | number)[] | null | undefined;

export function normalizeOptions<T = any>(opts: UiOptionsInput<T>): UiOption<T>[] {
  return (opts ?? []).map((o) =>
    typeof o === 'object' && o !== null ? (o as UiOption<T>) : ({ label: String(o), value: o as unknown as T }),
  );
}
