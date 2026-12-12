// Translate only an already failed native constraint. Release the temporary
// message after the browser displays it, even if React replaces the value.
export function localizeValidation({ target }: Event) {
  if (!(target instanceof HTMLInputElement || target instanceof HTMLSelectElement || target instanceof HTMLTextAreaElement)) return;
  const state = target.validity;
  if (state.valid || state.customError) return;
  let message = "";
  if (state.badInput) message = "Vui lòng nhập giá trị hợp lệ.";
  else if (state.valueMissing) message = target instanceof HTMLSelectElement || target.type === "checkbox"
    ? "Vui lòng chọn mục này." : "Vui lòng nhập thông tin này.";
  else if (state.patternMismatch) message = "Vui lòng nhập đúng định dạng yêu cầu.";
  else if (state.typeMismatch && target.type === "email") message = "Vui lòng nhập địa chỉ email hợp lệ.";
  else if (!(target instanceof HTMLSelectElement)) {
    if (state.tooShort) message = `Vui lòng nhập ít nhất ${target.minLength} ký tự.`;
    else if (state.tooLong) message = `Vui lòng nhập tối đa ${target.maxLength} ký tự.`;
    else if (target instanceof HTMLInputElement) {
      if (state.rangeUnderflow) message = `Giá trị tối thiểu là ${target.min}.`;
      else if (state.rangeOverflow) message = `Giá trị tối đa là ${target.max}.`;
      else if (state.stepMismatch) message = `Vui lòng nhập giá trị theo bước ${target.step || 1}.`;
    }
  }
  if (!message) return;
  target.setCustomValidity(message);
  setTimeout(() => {
    if (target.validationMessage === message) target.setCustomValidity("");
  }, 0);
}
