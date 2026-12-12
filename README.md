# Bạch Hổ Drive

Ứng dụng Android màn hình chia đôi cho Samsung DeX, phong cách đỏ–đen Bạch Hổ.
Chỉ dùng dịch vụ miễn phí, không quảng cáo, không tài khoản.

- **Bên trái — Lái xe:** tốc độ GPS khổ lớn, bong bóng tốc độ kéo thả trên bản đồ
  OpenStreetMap, cảnh báo quá tốc độ (nhấp nháy đỏ + tiếng bíp + giọng nói tiếng Việt),
  giới hạn tốc độ và camera tốc độ gần nhất lấy từ dữ liệu OpenStreetMap (Overpass)
  khi đoạn đường có dữ liệu, thời tiết từ Open-Meteo.
- **Bên phải — YouTube ghế phụ (v1.1.0):** mở thẳng YouTube bằng WebView nhúng
  ngay trong khung phải khi vào app, **không nhảy sang app YouTube ngoài**;
  liên kết muốn mở app ngoài cũng bị giữ lại trong khung. Chỉ có YouTube,
  không có dịch vụ giải trí khác. Có nút **← Quay lại**, **Trang chủ YouTube**,
  **Tải lại**; nút Back của máy quay lại lịch sử trang trước; video HTML5
  phóng toàn khung phải.

## Tải và cài đặt

1. Vào mục **Actions** của kho GitHub này, mở lần chạy mới nhất, tải
   **BachHoDrive-debug-apk** (hoặc vào **Releases** nếu có bản phát hành theo thẻ `v*`).
2. Giải nén (nếu tải từ Actions), chép file `BachHoDrive-debug.apk` vào điện thoại.
3. Mở file APK và cho phép **Cài đặt ứng dụng không rõ nguồn gốc** cho trình duyệt/
   trình quản lý file khi Android hỏi. Đây là bản debug tự build, không có trên Google Play.
4. Mở app, cấp quyền **Vị trí** để hiện tốc độ GPS, bản đồ và cảnh báo.
5. Trên Samsung DeX: mở app, app tự khóa ngang và chia đôi màn hình.
   Kéo bong bóng tốc độ tới vị trí dễ nhìn; vị trí được lưu cho lần sau.

## Cách dùng nhanh

- Chọn ngưỡng cảnh báo 40/50/60/80/90 km/h ở cột trái. Khi dữ liệu OpenStreetMap
  có giới hạn của đoạn đường, app ưu tiên giới hạn đó và ghi rõ “(OSM)”.
- Bật/tắt: bong bóng, tiếng bíp, giọng nói, cảnh báo camera.
- Cảnh báo camera hiện khi camera trong dữ liệu OSM cách xe khoảng 800 m trở xuống.
- YouTube: xem ngay trong khung phải; cookie được lưu trong app. Google có thể
  chặn đăng nhập tài khoản trong WebView nhúng với thông báo trình duyệt không
  an toàn, dù xem video không đăng nhập thường vẫn được. Khi đó trang sẽ tự
  báo, app không tự chuyển sang app YouTube ngoài.

## Quyền ứng dụng

- **Vị trí (GPS):** tính tốc độ, hiện vị trí trên bản đồ, tra giới hạn/camera gần xe.
- **Internet:** tải bản đồ OpenStreetMap, dữ liệu Overpass và thời tiết Open-Meteo.

App không gửi vị trí đi nơi nào khác ngoài các truy vấn bản đồ/dữ liệu đường/
thời tiết nêu trên, không có máy chủ riêng, không thu thập tài khoản.

## Giới hạn cần biết

- Dữ liệu giới hạn tốc độ và camera từ OpenStreetMap do cộng đồng đóng góp:
  nhiều đoạn đường ở Việt Nam **chưa có dữ liệu**, khi đó app ghi rõ và dùng
  ngưỡng tự chọn. Dữ liệu có thể sai hoặc cũ — biển báo thật trên đường luôn là chuẩn.
- Bong bóng tốc độ chỉ nổi **trong** Bạch Hổ Drive, không phủ lên ứng dụng khác.
- Tốc độ GPS có thể lệch vài km/h so với đồng hồ xe, nhất là khi tín hiệu yếu.
- App không đọc được pin xe hay cảm biến áp suất lốp.
- Chỉ thao tác màn hình khi xe đã đỗ an toàn; khung YouTube dành cho ghế phụ.

## Build từ mã nguồn

Yêu cầu JDK 17 và Gradle 8.9 (hoặc để GitHub Actions build tự động):

```bash
gradle assembleDebug
# APK tại app/build/outputs/apk/debug/app-debug.apk
```

Dự án Kotlin một Activity, không thư viện ngoài, minSdk 26, targetSdk 34.
