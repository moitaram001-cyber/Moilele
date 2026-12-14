# MOILELE – Meteor Client addon (Minecraft 1.21.11, Fabric, Java 21)

Đây CHỈ là phần `src/` + `fabric.mod.json`. Chưa được build hay test (xem "Trạng thái" bên dưới).

## Cài đặt dự án (một lần)
1. `git clone https://github.com/MeteorDevelopment/meteor-addon-template moilele-addon` (chọn nhánh/tag cho 1.21.11 nếu có).
2. Xóa `src/` của template, chép thư mục `src/` của gói này vào (thay `fabric.mod.json`, xóa file mixins/icon cũ của template
   hoặc đổi tên cho khớp; MOILELE không dùng mixin nên phải bỏ dòng "mixins" trong fabric.mod.json nếu còn).
3. Giữ nguyên `build.gradle`, `gradle.properties`, `settings.gradle` của template (đúng phiên bản Loom/Fabric/Meteor cho 1.21.11).
   Sửa `archives_base_name=moilele`, `maven_group=com.moilele`.
4. `./gradlew build` -> file jar ở `build/libs/`. Bỏ jar vào `mods/` cùng Meteor Client (1.21.11) và Fabric API.

## Dùng nhanh (không cần lệnh)
1. Bỏ file `.litematic` vào `.minecraft/schematics` (cùng thư mục Litematica).
2. Mở module MOILELE > settings > `schematic-file`, nhập tên file (ví dụ `Ngon`). Chọn `build-mode`.
3. Đứng ở góc bắt đầu xây, BẬT module. Nó tự đọc file, lấy chỗ đứng làm gốc rồi tự bắt đầu (`auto-start`).
4. Tắt module = dừng. Bật lại = đọc lại và lấy chỗ đứng mới làm gốc.

## Dùng
- Bỏ file `.litematic` hoặc `.nbt` vào `.minecraft/meteor-client/moilele/schematics/` (hoặc `.minecraft/schematics/`).
- Đứng ở góc bắt đầu xây, gõ: `.moilele load <tên file>` (origin = vị trí đứng).
- Bật module **MOILELE** (tab MOILELE), chọn Build Mode.
- `.moilele start | pause | resume | stop | reset | status | origin | rotate <0|90|180|270> | list`
- Settings > Safety > Emergency Stop Key: đặt phím dừng khẩn cấp.
- Hotbar slot 9 (đổi được) là ô dùng để đổi block từ inventory vào – vật phẩm ở ô đó sẽ được hoán đổi (không bị vứt).

## Trạng thái (trung thực)
Viết xong, CHƯA build, CHƯA chạy trong game. Tên class/method dựa trên yarn mapping + Meteor API mà mình nhớ,
có thể lệch ở 1.21.11. Nếu `gradlew build` báo lỗi, gửi nguyên log để sửa.

Đã viết (chưa test):
- Đọc .litematic và .nbt (structure vanilla); xoay 0/90/180/270; quét tiến độ theo từng lát (không đơ game)
- 3 mode: MANUAL (tự chọn đúng block vào tay theo ô đang nhìn), SEMI AUTO, FULL AUTO
- Chọn block từ inventory, đổi vào hotbar, đặt block (BlockUtils.place của Meteor), xác nhận kết quả, thử lại
- A* pathfinding chia nhỏ theo tick: đi, nhảy bậc 1 block, nhảy xuống tối đa N block, tránh nước/dung nham/lửa/xương rồng...
- Auto sprint, auto jump, tránh vật cản (qua pathfinding), thông báo thiếu block
- An toàn: dừng khẩn cấp (phím + `.moilele pause`), dừng khi rơi/gần Void/gần dung nham/thiếu block/đổi thế giới/thoát game
- Không phá block nào. Không có gì liên quan tới việc né anti-cheat.

CHƯA làm:
- Auto Bridge, Auto Tower
- GUI/HUD riêng (hiện điều khiển bằng lệnh + settings; tiến độ hiện ở info của module)
- Đặt block theo đúng hướng (bậc thang, cửa, hopper, v.v.): hiện chỉ đặt đúng loại block, hướng theo cách đặt mặc định
- Định dạng .schem (Sponge/WorldEdit)
- Tự giành lại quyền điều khiển khi người chơi bấm phím di chuyển (hiện dùng Emergency Stop key hoặc .moilele pause)
- Easy Place ở MANUAL mới chỉ tự chọn block, chưa tự xoay hướng/đặt
