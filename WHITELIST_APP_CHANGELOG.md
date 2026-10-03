# Whitelist redesign

## Schema mới
`whitelist.json` lưu danh sách `WhitelistApp` thay vì `WhitelistEntry[]`.

Mỗi app có:
- `appName`: tên phần mềm hiển thị cho quản trị viên.
- `imageUrl`: để dành cho icon/ảnh ứng dụng, mặc định rỗng.
- `isAccept`: bật/tắt toàn bộ app.
- `whitelistEntries`: danh sách executable/process liên quan thuộc app.

## Luồng UI
- Giữ nguyên `ExecGuardSuggestionService` và `execguard_suggestions.json`.
- Bảng ứng viên có checkbox từng dòng.
- Checkbox trên header để chọn tất cả ứng viên đang hiển thị.
- Nút `Gộp thành 1 phần mềm` mở modal nhập tên app.
- Xác nhận sẽ tính SHA-256 cho các executable, tạo `WhitelistApp` và xóa các ứng viên đã chọn khỏi suggestions.
- App mới được bật (`isAccept=true`) ngay sau khi gộp.
- Bên trái hiển thị danh sách app và checkbox bật/tắt; chọn app sẽ xem các entry bên trong.
- Xóa app sẽ xóa toàn bộ nhóm entry của app đó.

## ExecGuard
`WhitelistService` vẫn tạo snapshot phẳng từ những app `isAccept=true` để `ExecGuardService` không phải đọc file JSON trong hot path.

Khi một executable được kiểm tra:
1. Lấy basename/fallback process name.
2. Duyệt entries của các app đang bật.
3. Nếu có entry cùng tên và không có hash -> cho phép.
4. Nếu entry có hash -> tính SHA-256 một lần và đối chiếu; chỉ cần một entry khớp là cho phép.
5. Không có entry khớp -> deny.

## Schema migration
Nếu `whitelist.json` vẫn là schema cũ `WhitelistEntry[]`, service sẽ không cố giữ dữ liệu cũ; file được reset về `[]` để chuyển sang schema mới. Việc tạo app sau đó sẽ ghi theo schema `WhitelistApp[]`.
