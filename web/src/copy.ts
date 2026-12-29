export type Copy = {
  lang: string;
  slips: Record<'account' | 'trial' | 'update' | 'banjen' | 'yours' | 'turn', string>;
  labels: import('./story/controls').Labels;
};
