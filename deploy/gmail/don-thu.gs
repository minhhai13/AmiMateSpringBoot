// Tự dọn hộp thư AmiMate, để đúng lời hứa giữ thư tối đa 90 ngày trong trang chính sách.
// Dán vào https://script.google.com bằng tài khoản Gmail của AmiMate, chạy hàm caiDat một lần.
// Thư quá 55 ngày vào Thùng rác, Gmail xóa hẳn sau 30 ngày nữa. Thư do Google gửi thì giữ lại.
const SO_NGAY = 55;

function caiDat() {
  ScriptApp.getProjectTriggers().forEach((t) => ScriptApp.deleteTrigger(t));
  ScriptApp.newTrigger('donThu').timeBased().everyDays(1).atHour(4).create();
  donThu();
}

function donThu() {
  const moc = Date.now() - SO_NGAY * 24 * 60 * 60 * 1000;
  let soThu = 0;
  // Một chuỗi có thể gồm cả thư cũ lẫn mới, nên xét từng thư.
  GmailApp.search(`in:anywhere -in:trash older_than:${SO_NGAY}d -from:google.com`, 0, 200).forEach((chuoi) => {
    chuoi.getMessages().forEach((thu) => {
      const cuaGoogle = /@([\w-]+\.)*google\.com>?\s*$/i.test(thu.getFrom());
      if (!thu.isInTrash() && !cuaGoogle && thu.getDate().getTime() < moc) {
        thu.moveToTrash();
        soThu++;
      }
    });
  });
  console.log(`Đã chuyển ${soThu} thư vào Thùng rác`);
}
