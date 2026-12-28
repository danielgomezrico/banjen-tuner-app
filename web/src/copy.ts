export type Copy = {
  lang: string;
  slips: Record<'account' | 'ad' | 'mic' | 'trial' | 'update' | 'banjen' | 'yours', string>;
  labels: import('./story/controls').Labels;
};
