export function canCorrect(
  status: string,
  day: string,
  today: string,
  blockers: string[],
  pendingSteps: number,
) {
  return (
    status === "APPROVED" &&
    day <= today &&
    !blockers.length &&
    pendingSteps === 0
  );
}
