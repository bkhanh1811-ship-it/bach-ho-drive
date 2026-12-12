# Bạch Hổ Drive

Ứng dụng Android màn hình chia đôi cho Samsung DeX, phong cách đỏ–đen Bạch Hổ.
Chỉ dùng dịch vụ miễn phí, không quảng cáo, không tài khoản.

- **Bên trái — Lái xe:** tốc độ GPS khổ lớn đã lọc trôi (đứng yên hiện 0 km/h,
  một mẫu GPS nhiễu không làm nhảy tốc độ), bong bóng tốc độ kéo thả trên bản đồ
  OpenStreetMap, cảnh báo quá tốc độ (nhấp nháy đỏ + tiếng bíp + giọng nói tiếng
  Việt), giới hạn tốc độ của đoạn đường gần nhất và camera tốc độ gần nhất lấy từ
  dữ liệu OpenStreetMap (Overpass) khi có dữ liệu, thời tiết từ Open-Meteo.
- **Bên phải — YouTube ghế phụ:** mở thẳng YouTube bản mobile bằng WebView nhúng
  ngay trong khung phải, xem **không cần đăng nhập**, không tự chuyển tới trang
  đăng nhập Google. Chỉ có YouTube, không có dịch vụ giải trí khác. Có nút
  **← Quay lại**, **Trang chủ YouTube**, **Tải lại** và **Mở YouTube app**
  (phương án dự phòng khi cần đăng nhập/tài khoản; app thử mở ở cửa sổ kề bên
  để giữ Bạch Hổ Drive nếu máy hỗ trợ multi-window). Nút Back của máy quay lại
  lịch sử trang trước; video HTML5 phóng toàn khung phải.

## Bản đồ luôn hiện (v1.2.1)

- Bố cục cột trái đã gọn lại: tiêu đề 1 dòng, tốc độ/thời tiết/trạng thái,
  ngưỡng dự phòng và công tắc thấp hơn; bản đồ OpenStreetMap nằm ngay dưới
  tốc độ với chiều cao tối thiểu 130dp và nhận toàn bộ phần màn hình còn lại,
  không bị ép mất trên điện thoại ngang hay Samsung DeX.
- Bong bóng tốc độ vẫn kéo thả được trên bản đồ. Nếu mạng/thư viện bản đồ lỗi,
  khung bản đồ hiện thông báo rõ thay vì đen trống; marker vị trí vẫn pan theo GPS.

## Giới hạn tốc độ và ngưỡng dự phòng (v1.2.0)

- App tìm các đoạn đường lái xe được quanh xe, chọn đoạn **gần nhất và đúng
  hướng chạy nhất**, rồi đọc `maxspeed`, `maxspeed:forward/backward` theo chiều
  đi, giới hạn có điều kiện đơn giản theo ngày/giờ khi đọc chắc chắn, cùng
  `source:maxspeed`/`traffic_sign` khi dữ liệu có ghi.
- Nếu đoạn đường gần nhất **chưa có dữ liệu biển báo**, app ghi rõ
  **“Chưa có dữ liệu biển báo đoạn này”** và không bịa giới hạn. Các nút
  40/50/60/80/90 chỉ là **ngưỡng cảnh báo dự phòng** do người dùng chọn; khi
  cảnh báo theo ngưỡng này app ghi rõ là ngưỡng dự phòng, không gọi là giới hạn.
- Dữ liệu OpenStreetMap do cộng đồng đóng góp: nhiều đoạn đường ở Việt Nam còn
  thiếu giới hạn tốc độ/camera, dữ liệu có thể sai hoặc cũ. **Biển báo thực tế
  ngoài đường luôn ưu tiên** và là chuẩn để lái xe.
- GPS trong nhà/khu vực tín hiệu yếu có thể trôi; app dùng độ chính xác, thời
  gian mẫu, khoảng cách dịch chuyển thật và làm mượt để hiện 0 km/h khi đứng
  yên, đồng thời ghi trạng thái “Đang đứng yên” hoặc “GPS yếu” khi phù hợp.

## Tải và cài đặt

1. Vào mục **Releases** của kho GitHub này, tải `BachHoDrive-debug.apk` ở bản
   mới nhất (hoặc vào **Actions**, mở lần chạy mới nhất và tải artifact
   **BachHoDrive-debug-apk** rồi giải nén).
2. Chép file APK vào điện thoại, mở file và cho phép **Cài đặt ứng dụng không
   rõ nguồn gốc** cho trình duyệt/trình quản lý file khi Android hỏi. Đây là bản
   debug tự build, không có trên Google Play.
3. Mở app, cấp quyền **Vị trí** để hiện tốc độ GPS, bản đồ và cảnh báo.
4. Trên Samsung DeX: mở app, app tự khóa ngang và chia đôi màn hình.
   Kéo bong bóng tốc độ tới vị trí dễ nhìn; vị trí được lưu cho lần sau.

## Cách dùng nhanh

- Chọn ngưỡng cảnh báo dự phòng 40/50/60/80/90 km/h ở cột trái. Khi dữ liệu
  OpenStreetMap có giới hạn biển báo của đoạn đường, app ưu tiên giới hạn đó
  và ghi rõ nguồn OSM.
- Bật/tắt: bong bóng, tiếng bíp, giọng nói, cảnh báo camera.
- Cảnh báo camera hiện khi camera trong dữ liệu OSM cách xe khoảng 800 m trở xuống.
- YouTube: xem ngay trong khung phải, không cần đăng nhập. Google chặn đăng
  nhập tài khoản trong WebView nhúng vì bảo mật; app không giả mạo để vượt qua.
  Cần đăng nhập, lịch sử, đăng ký kênh hay Premium thì bấm **Mở YouTube app**.

## Quyền ứng dụng

- **Vị trí (GPS):** tính tốc độ, hiện vị trí trên bản đồ, tra giới hạn/camera gần xe.
- **Internet:** tải bản đồ OpenStreetMap, dữ liệu Overpass, thời tiết Open-Meteo
  và YouTube bản mobile trong khung ghế phụ.

App không gửi vị trí đi nơi nào khác ngoài các truy vấn bản đồ/dữ liệu đường/
thời tiết nêu trên, không có máy chủ riêng, không thu thập tài khoản.

## Giới hạn cần biết

- Bong bóng tốc độ chỉ nổi **trong** Bạch Hổ Drive, không phủ lên ứng dụng khác.
- Tốc độ GPS có thể lệch vài km/h so với đồng hồ xe, nhất là khi tín hiệu yếu;
  app ưu tiên hiện 0 khi đứng yên nên lúc mới lăn bánh tốc độ thấp có thể hiện
  chậm hơn một nhịp.
- App không đọc được pin xe hay cảm biến áp suất lốp.
- Chỉ thao tác màn hình khi xe đã đỗ an toàn; khung YouTube dành cho ghế phụ.

## Build từ mã nguồn

Yêu cầu JDK 17 và Gradle 8.9 (hoặc để GitHub Actions build tự động):

```bash
gradle assembleDebug
# APK tại app/build/outputs/apk/debug/app-debug.apk
```

Dự án Kotlin một Activity, không thư viện ngoài, minSdk 26, targetSdk 34.
