export function scorePassword(password: string) {
  const rules = [
    { id: "len", label: "8+ characters", met: password.length >= 8 },
    { id: "upper", label: "Uppercase", met: /[A-Z]/.test(password) },
    { id: "lower", label: "Lowercase", met: /[a-z]/.test(password) },
    { id: "num", label: "Number", met: /\d/.test(password) },
  ];
  const score = rules.filter((r) => r.met).length;
  const label = score <= 1 ? "Weak" : score === 2 ? "Fair" : score === 3 ? "Good" : "Strong";
  return { score, label, rules };
}
