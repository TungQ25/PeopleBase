export const deductionFields = {
  bhxhAmount: "BHXH",
  bhytAmount: "BHYT",
  bhtnAmount: "BHTN",
  pitAmount: "Thuế TNCN",
};
export const deductionKeys = Object.keys(deductionFields) as (keyof typeof deductionFields)[];
export type InputRecord = {
  sourceNote: string | null;
  decision: {
    enteredById: number;
    enteredAt: string;
    confirmed: boolean;
    confirmedById: number | null;
    confirmedAt: string | null;
  };
};
export type Deduction = InputRecord & Record<keyof typeof deductionFields, number> & {
  versionNo: number;
  importBatchId: number | null;
};
