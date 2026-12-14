export function seconds(value: number) {
  const n = Math.abs(value),
    minutes = Math.floor(n / 60),
    rest = Number((n % 60).toFixed(12));
  return (
    (value < 0 ? "−" : "") +
    minutes +
    " phút" +
    (rest ? " " + rest + " giây" : "")
  );
}
