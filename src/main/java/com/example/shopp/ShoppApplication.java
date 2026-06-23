package com.example.shopp;

import com.example.shopp.model.*;
import com.example.shopp.repository.*;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.crypto.password.PasswordEncoder;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@SpringBootApplication
@EnableScheduling
public class ShoppApplication {

	public static void main(String[] args) {
		SpringApplication.run(ShoppApplication.class, args);
	}

	@Bean
	public CommandLineRunner dataSeeder(UserRepository userRepo,
	                                    ProductRepository productRepo,
	                                    OrderRepository orderRepo,
	                                    ChatRepository chatRepo,
	                                    NotificationRepository notificationRepo, // Thêm để seed thông báo mẫu
	                                    PasswordEncoder encoder) {
		return args -> {
			// --- 1. TẠO HỆ THỐNG TÀI KHOẢN (ADMIN & MULTI-STAFF) ---
			if (userRepo.count() == 0) {
				// Admin gốc điều hành
				User admin = new User("1L", "a", encoder.encode("123"), "Chủ Cửa Hàng Tổng", "ADMIN", null, "Full-time");
				userRepo.save(admin);

				// Tạo chuỗi 3 nhân viên full 3 ca làm việc để test chuyển kênh chat riêng biệt
				User staff1 = new User("101L", "s1", encoder.encode("123"), "Nguyễn Văn Đại", "STAFF", "1L", "Ca Sáng (07:00 - 15:00)");
				User staff2 = new User("102L", "staff2", encoder.encode("123"), "Trần Thị Hồng", "STAFF", "1L", "Ca Chiều (15:00 - 23:00)");
				User staff3 = new User("103L", "staff3", encoder.encode("123"), "Lê Hoàng Nam", "STAFF", "1L", "Ca Đêm (23:00 - 07:00)");

				userRepo.saveAll(List.of(staff1, staff2, staff3));
				System.out.println(">> [SEED] Đã đồng bộ 1 Admin và 3 Nhân viên trực ban 3 ca.");
			}

			// Lấy thực thể ra để phục vụ ánh xạ quan hệ dữ liệu phía dưới
			User adminUser = userRepo.findByUsername("a").orElse(null);
			User s1 = userRepo.findById("101L").orElse(null);
			User s2 = userRepo.findById("102L").orElse(null);

			// --- 2. TẠO KHO HÀNG ĐA DẠNG (Bao gồm sản phẩm cháy hàng & sắp hết hàng) ---
			if (productRepo.count() == 0 && adminUser != null) {
				List<Product> mockProducts = List.of(
						// Hàng cao cấp - số lượng bình thường
						new Product(null, "iPhone 15 Pro Max 256GB", 30000000.0, 45, "Điện thoại", "/uploads/ip15.jpg", "1L", null),
						new Product(null, "MacBook Pro M3 14-inch", 42000000.0, 20, "Laptop", "/uploads/macm3.jpg", "1L", null),
						new Product(null, "iPad Air 6 M2 Wifi", 17000000.0, 15, "Máy tính bảng", "/uploads/ipad6.jpg", "1L", null),

						// Hàng SẮP HẾT HÀNG (Dưới 5 món) -> Để kích hoạt Stream song song lọc cảnh báo Badge Đỏ
						new Product(null, "Tai nghe AirPods Pro Gen 2", 5500000.0, 3, "Phụ kiện", "/uploads/airpods.jpg", "1L", null),
						new Product(null, "Sạc nhanh Anker 65W Trio", 850000.0, 2, "Phụ kiện", "/uploads/anker.jpg", "1L", null),
						new Product(null, "Chuột Magic Mouse 3 Black", 2400000.0, 4, "Phụ kiện", "/uploads/mouse.jpg", "1L", null),

						// Hàng ĐÃ CHÁY HÀNG (0 món) -> Test chặn bấm nút POS Front-end
						new Product(null, "Bút Apple Pencil Pro", 3500000.0, 0, "Phụ kiện", "/uploads/pencil.jpg", "1L", null)
				);
				productRepo.saveAll(mockProducts);
				System.out.println(">> [SEED] Đã nạp kho 7 mặt hàng chiến lược (Có sẵn hàng, sắp hết hàng, cháy hàng).");
			}

			List<Product> products = productRepo.findAll();

			// --- 3. TẠO DANH SÁCH THÔNG BÁO HỆ THỐNG MẪU ---
			if (notificationRepo.count() == 0 && !products.isEmpty()) {
				List<Notification> mockNotifications = List.of(
						new Notification(null, "Sản phẩm 'Tai nghe AirPods Pro Gen 2' chỉ còn 3 chiếc trong kho!", "1L", "LOW_STOCK", false, LocalDateTime.now().minusHours(2)),
						new Notification(null, "Sản phẩm 'Sạc nhanh Anker 65W Trio' sắp chạm mốc nguy hiểm (Còn 2)!", "1L", "LOW_STOCK", false, LocalDateTime.now().minusMinutes(45)),
						new Notification(null, "Cảnh báo khẩn cấp: Sản phẩm 'Bút Apple Pencil Pro' đã hoàn toàn cháy hàng!", "1L", "OUT_OF_STOCK", false, LocalDateTime.now().minusDays(1)),
						new Notification(null, "Hệ thống bảo trì cổng Socket định kỳ thành công.", "1L", "SYSTEM", true, LocalDateTime.now().minusDays(2))
				);
				notificationRepo.saveAll(mockNotifications);
				System.out.println(">> [SEED] Đã tạo 4 thông báo điều hành hệ thống mẫu.");
			}

			// --- 4. TẠO BỘ DOANH SỐ LỚN (Định dạng phân bổ biểu đồ ngày/tháng của năm 2026) ---
			if (orderRepo.count() == 0 && !products.isEmpty() && s1 != null && s2 != null) {
				Product p1 = products.get(0); // iPhone
				Product p2 = products.get(1); // MacBook
				Product p3 = products.get(3); // AirPods

				List<Order> batchOrders = new ArrayList<>();

				// ĐƠN HÀNG THÁNG 5/2026 (Để test bộ lọc Doanh thu tháng cũ)
				Order oMay1 = new Order(null, "Lê Minh Triết", LocalDateTime.of(2026, 5, 12, 10, 15), 35500000.0, null, null, s1);
				oMay1.setItems(List.of(new OrderItem(null, p1, 1, p1.getPrice()), new OrderItem(null, p3, 1, p3.getPrice())));
				batchOrders.add(oMay1);

				Order oMay2 = new Order(null, "Phạm Hoàng Long", LocalDateTime.of(2026, 5, 28, 16, 40), 42000000.0, null, null, s2);
				oMay2.setItems(List.of(new OrderItem(null, p2, 1, p2.getPrice())));
				batchOrders.add(oMay2);

				// ĐƠN HÀNG THÁNG 6/2026 (Tháng hiện tại - rải đều các ngày gần đây để test tìm kiếm theo Ngày)
				// Đơn ngày 20/06
				Order oJune1 = new Order(null, "Vương Đình Tú", LocalDateTime.of(2026, 6, 20, 9, 0), 30000000.0, null, null, s1);
				oJune1.setItems(List.of(new OrderItem(null, p1, 1, p1.getPrice())));
				batchOrders.add(oJune1);

				// Đơn ngày 21/06
				Order oJune2 = new Order(null, "Hoàng Thục Quyên", LocalDateTime.of(2026, 6, 21, 14, 25), 5500000.0, null, null, s2);
				oJune2.setItems(List.of(new OrderItem(null, p3, 1, p3.getPrice())));
				batchOrders.add(oJune2);

				// Đơn ngày 22/06 (Hôm qua)
				Order oJune3 = new Order(null, "Đặng Chí Hùng", LocalDateTime.of(2026, 6, 22, 11, 10), 72000000.0, null, null, s1);
				oJune3.setItems(List.of(new OrderItem(null, p1, 1, p1.getPrice()), new OrderItem(null, p2, 1, p2.getPrice())));
				batchOrders.add(oJune3);

				// Đơn ngày 23/06 (Hôm nay)
				// Sửa lại dòng tạo đơn hàng số 4 như sau:
				Order oJune4 = new Order(null, "Khách Vãng Lai", LocalDateTime.now().minusMinutes(30), 5500000.0, null, List.of(new OrderItem(null, p3, 1, p3.getPrice())), s2);oJune4.setItems(List.of(new OrderItem(null, p3, 1, p3.getPrice())));
				oJune4.setTotalPrice(5500000.0);
				batchOrders.add(oJune4);

				orderRepo.saveAll(batchOrders);
				System.out.println(">> [SEED] Đã phân bổ chuỗi hóa đơn doanh số cao khắp Tháng 5 và Tháng 6 năm 2026.");
			}

			// --- 5. TẠO LỊCH SỬ CHAT NỘI BỘ (Chống trùng lặp, đầy đủ luồng kênh chung & riêng) ---
			if (chatRepo.count() == 0) {
				// Định nghĩa các tin nhắn mẫu dùng Setters để đảm bảo an toàn tuyệt đối cấu trúc thực thể
				List<ChatMessage> mockChats = new ArrayList<>();

				// Kênh chung hệ thống (ALL)
				ChatMessage c1 = new ChatMessage();
				c1.setSender("a"); c1.setContent("Chào toàn thể anh em ca trực hôm nay, kiểm tra kho hàng kỹ nhé!");
				c1.setReceiver("ALL"); c1.setAdminGroupId("1L"); c1.setTimestamp(LocalDateTime.now().minusHours(5));
				mockChats.add(c1);

				ChatMessage c2 = new ChatMessage();
				c2.setSender("staff1"); c2.setContent("Dạ rõ thưa sếp! Kho ca sáng đã kiểm tra ổn định ạ.");
				c2.setReceiver("ALL"); c2.setAdminGroupId("1L"); c2.setTimestamp(LocalDateTime.now().minusHours(4));
				mockChats.add(c2);

				// Kênh trò chuyện riêng (🔒 Giữa Admin và Nhân viên 1)
				ChatMessage c3 = new ChatMessage();
				c3.setSender("staff1"); c3.setContent("Sếp ơi, mã Airpods Pro Gen 2 khách hỏi nhiều mà kho sắp cạn rồi ạ.");
				c3.setReceiver("a"); c3.setAdminGroupId("1L"); c3.setTimestamp(LocalDateTime.now().minusHours(2));
				mockChats.add(c3);

				ChatMessage c4 = new ChatMessage();
				c4.setSender("a"); c4.setContent("Anh đã nhận thông tin, lát anh duyệt lệnh nhập thêm 50 chiếc.");
				c4.setReceiver("staff1"); c4.setAdminGroupId("1L"); c4.setTimestamp(LocalDateTime.now().minusHours(1));
				mockChats.add(c4);

				chatRepo.saveAll(mockChats);
				System.out.println(">> [SEED] Đã dựng thành công hội thoại điều hành mẫu (Kênh chung & Kênh riêng).");
			}
		};
	}
}