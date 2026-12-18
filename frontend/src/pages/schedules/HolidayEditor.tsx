import { useState } from "react";
import { DateTimeField } from "../../components/DateTimeField";
import { Editor } from "./common";
import { date, post } from "./data";
import { holidayTypes } from "./calendarMonth";

export type Holiday = {
  id: number;
  date: string;
  name: string;
  dayType: keyof typeof holidayTypes;
  revisionNo: number;
  active: boolean;
  createdById: number | null;
  createdAt: string | null;
};

export type HolidayEdit = { item?: Holiday; day?: string; correction?: boolean };
type CorrectionReceipt = {
  calendarId: number;
  revisionNo: number;
  corrections: { pendingCorrectionIssueIds: number[] }[];
};
export type HolidayReceipt = { id: number; day: string; text: string; warning?: boolean };

export function HolidayEditor({ edit, canCorrect, close, saved }: {
  edit: HolidayEdit;
  canCorrect: boolean;
  close: () => void;
  saved: (receipt: HolidayReceipt) => void;
}) {
  const [correction, setCorrection] = useState(!!edit.correction);
  const [active, setActive] = useState(edit.item?.active ?? true);
  const item = edit.item;
  const correcting = canCorrect && correction;
  return (
    <Editor
      title={correcting ? "Hiệu chỉnh nguồn ngày nghỉ" : item ? "Điều chỉnh ngày nghỉ" : "Thêm ngày nghỉ"}
      submit={correcting ? "Ghi hiệu chỉnh nguồn" : "Lưu ngày nghỉ"}
      close={close}
      save={async (values) => {
        const body = { name: values.name, dayType: values.dayType, reason: values.reason };
        if (correcting) {
          const result = await post<CorrectionReceipt>("calendar-days/corrections", {
            ...body,
            workDate: values.date,
            expectedRevisionNo: item?.revisionNo ?? -1,
            active,
          });
          const pending = result.corrections.reduce(
            (count, change) => count + change.pendingCorrectionIssueIds.length, 0,
          );
          saved({
            id: result.calendarId,
            day: values.date,
            text: "Đã hiệu chỉnh " + date(values.date) + " · v" + result.revisionNo +
              " · " + result.corrections.length + " bản ghi nguồn lịch." +
              (pending ? " Còn " + pending + " vấn đề cần đối soát." : ""),
            warning: pending > 0,
          });
          return;
        }
        const result = await post<Holiday>(
          item ? "calendar-days/" + item.id + "/adjustments" : "calendar-days",
          item ? { ...body, active, expectedRevisionNo: item.revisionNo } : { ...body, date: values.date },
        );
        saved({
          id: result.id,
          day: result.date,
          text: (result.active ? "Đã lưu " : "Đã ngừng áp dụng ") + result.name +
            " · " + date(result.date) + " · v" + result.revisionNo,
        });
      }}
      hint={
        <>
          <strong>Ảnh hưởng đến chấm công. </strong>
          Ngày nghỉ đang áp dụng miễn nghĩa vụ chấm công thường. Hệ thống giữ
          dấu vết ca theo lịch và quyết định nghỉ phép đã duyệt.{" "}
          {correcting
            ? "Hiệu chỉnh áp dụng cho toàn công ty. Hệ thống kiểm dữ liệu đã chốt và nguồn phụ thuộc trước khi ghi."
            : "Chỉ cập nhật thông thường cho ngày tương lai chưa được dùng làm nguồn."}
        </>
      }
    >
      <label className="wide">
        Tên ngày nghỉ
        <input name="name" maxLength={150} required defaultValue={item?.name} />
      </label>
      <label className="wide">
        Ngày
        <DateTimeField kind="date" required name="date" readOnly={!!item} defaultValue={item?.date ?? edit.day} />
      </label>
      <label className="wide">
        Thời lượng
        <input readOnly value="Cả ngày" />
      </label>
      <label className="wide">
        Loại ngày
        <select name="dayType" defaultValue={item?.dayType ?? "PUBLIC_HOLIDAY"}>
          {Object.entries(holidayTypes).map(([key, value]) => <option key={key} value={key}>{value}</option>)}
        </select>
      </label>
      {item && (
        <label className="wide">
          Trạng thái
          <select value={String(active)} onChange={(event) => setActive(event.target.value === "true")}>
            <option value="true">Đang áp dụng</option>
            <option value="false">Ngừng áp dụng</option>
          </select>
        </label>
      )}
      {canCorrect && (
        <label className="wide">
          Cách ghi
          <select value={correcting ? "correct" : "normal"} onChange={(event) => setCorrection(event.target.value === "correct")}>
            <option value="normal">Cập nhật thông thường</option>
            <option value="correct">Hiệu chỉnh nguồn toàn công ty</option>
          </select>
        </label>
      )}
    </Editor>
  );
}
