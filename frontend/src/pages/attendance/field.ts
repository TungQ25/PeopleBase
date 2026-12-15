export const field = (f: FormData, name: string) =>
  String(f.get(name) ?? "").trim();
