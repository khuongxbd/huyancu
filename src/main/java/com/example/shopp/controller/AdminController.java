package com.example.shopp.controller;

import com.example.shopp.model.*;
import com.example.shopp.repository.*;
import com.example.shopp.service.NotificationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.nio.file.*;
import java.util.List;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

@Controller
@RequestMapping("/admin")
public class AdminController {

    @Autowired private ProductRepository productRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private ChatRepository chatRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private NotificationService notificationService;

    @Value("${upload.dir}")
    private String uploadDir;

    // --- 1. TRANG DASHBOARD TỔNG ---
    @GetMapping("/dashboard")
    public String dashboard(Model model, @AuthenticationPrincipal UserDetails userDetails) {
        User admin = userRepository.findByUsername(userDetails.getUsername()).orElseThrow();
        model.addAttribute("admin", admin);

        List<Product> allProducts = productRepository.findAll();
        model.addAttribute("products", allProducts);

        List<Product> lowStockProducts = allProducts.parallelStream()
                .filter(p -> p.getQuantity() != null && p.getQuantity() <= 5)
                .toList();
        model.addAttribute("notifications", lowStockProducts);

        List<User> staffs = userRepository.findByAdminId(admin.getId()).parallelStream().toList();
        model.addAttribute("staffs", staffs);

        List<Order> histories = orderRepository.findAllByOrderByOrderDateDesc();
        model.addAttribute("histories", histories);

        java.time.LocalDate now = java.time.LocalDate.now();
        int currentMonth = now.getMonthValue();
        int currentYear = now.getYear();

        List<Order> monthOrders = histories.stream()
                .filter(o -> o.getOrderDate().getMonthValue() == currentMonth && o.getOrderDate().getYear() == currentYear)
                .toList();

        java.util.Map<String, Object> stats = calculateAdvancedStats(monthOrders);

        model.addAttribute("defaultRevenue", stats.get("revenue"));
        model.addAttribute("defaultOrderCount", stats.get("orderCount"));
        model.addAttribute("defaultTopProduct", stats.get("topProduct"));
        model.addAttribute("defaultTopStaff", stats.get("topStaff"));
        model.addAttribute("currentMonth", currentMonth);
        model.addAttribute("currentYear", currentYear);

        List<Notification> dbNotifications = notificationService.getNotifications(admin.getId());
        long unreadCount = notificationService.countUnread(admin.getId());
        model.addAttribute("dbNotifications", dbNotifications);
        model.addAttribute("unreadCount", unreadCount);

        return "admin/dashboard";
    }

    // --- 2. XỬ LÝ HÀNG HÓA (THÊM, SỬA) ---
    @PostMapping("/products/save")
    public String saveProduct(@ModelAttribute Product product,
                              @RequestParam("imageFile") MultipartFile file,
                              @AuthenticationPrincipal UserDetails userDetails) {
        try {
            User admin = userRepository.findByUsername(userDetails.getUsername()).orElseThrow();
            product.setAdminId(admin.getId());

            if (!file.isEmpty()) {
                String fileName = System.currentTimeMillis() + "_" + file.getOriginalFilename();
                Path uploadPath = Paths.get(uploadDir);
                if (!Files.exists(uploadPath)) {
                    Files.createDirectories(uploadPath);
                }
                // Copy luồng dữ liệu file luân phiên chống lock file hệ thống
                Files.copy(file.getInputStream(), uploadPath.resolve(fileName), StandardCopyOption.REPLACE_EXISTING);
                product.setImage("/uploads/" + fileName);
            } else if (product.getId() != null) {
                Product old = productRepository.findById(product.getId()).orElse(null);
                if (old != null) product.setImage(old.getImage());
            }

            productRepository.save(product);
        } catch (Exception e) {
            e.printStackTrace();
        }
        return "redirect:/admin/dashboard?tab=products";
    }

    // --- 3. XỬ LÝ TẠO NHÂN VIÊN (ĐẶC BIỆT CẦN THREAD-SAFE) ---
    @PostMapping("/staffs/save")
    public String saveStaff(@ModelAttribute User staff) {
        staff.setRole("STAFF");
        String currentAdminId = staff.getAdminId();

        synchronized (this) {
            long currentStaffCount = userRepository.countByRoleAndAdminId("STAFF", currentAdminId);
            String generatedId = (currentStaffCount + 1) + currentAdminId;
            staff.setId(generatedId);
        }

        String encodedPassword = passwordEncoder.encode(staff.getPassword());
        staff.setPassword(encodedPassword);

        userRepository.save(staff);
        return "redirect:/admin/dashboard?tab=staffs";
    }

    @GetMapping("/staffs/delete/{id}")
    public String deleteStaff(@PathVariable String id) {
        userRepository.deleteById(id);
        return "redirect:/admin/dashboard?tab=staffs";
    }

    @GetMapping("/products/delete/{id}")
    public String deleteProduct(@PathVariable Long id) {
        productRepository.deleteById(id);
        return "redirect:/admin/dashboard?tab=products";
    }

    @GetMapping("/staffs/details/{id}")
    public String viewStaffDetails(@PathVariable String id, Model model) {
        User staff = userRepository.findById(id).orElseThrow();
        List<Order> orders = orderRepository.findByStaffId(id);

        model.addAttribute("staff", staff);
        model.addAttribute("orders", orders);

        double totalRevenue = orders.parallelStream()
                .mapToDouble(Order::getTotalPrice)
                .sum();
        model.addAttribute("totalRevenue", totalRevenue);

        return "admin/staff-details";
    }

    // --- 4. BÁO CÁO THỐNG KÊ DOANH THU ---
    @GetMapping("/reports")
    @ResponseBody
    public java.util.Map<String, Object> getReport(@RequestParam(required = false) String date,
                                                   @RequestParam(required = false) Integer month,
                                                   @RequestParam(required = false) Integer year) {
        List<Order> allOrders = orderRepository.findAll();
        List<Order> filteredOrders;

        if (date != null && !date.isEmpty()) {
            filteredOrders = allOrders.stream()
                    .filter(o -> o.getOrderDate().toLocalDate().toString().equals(date))
                    .toList();
        } else if (month != null && year != null) {
            filteredOrders = allOrders.stream()
                    .filter(o -> o.getOrderDate().getMonthValue() == month && o.getOrderDate().getYear() == year)
                    .toList();
        } else {
            filteredOrders = List.of();
        }

        return calculateAdvancedStats(filteredOrders);
    }

    private java.util.Map<String, Object> calculateAdvancedStats(List<Order> orders) {
        java.util.Map<String, Object> resultMap = new java.util.HashMap<>();

        // 1. Tính tổng doanh thu
        double revenue = orders.stream().mapToDouble(Order::getTotalPrice).sum();

        // 2. Tổng số đơn hàng
        int orderCount = orders.size();

        // 3. Tìm sản phẩm mua nhiều nhất (FlatMap gom item -> GroupingBy tên -> Sum số lượng)
        String topProduct = orders.stream()
                .flatMap(o -> o.getItems() != null ? o.getItems().stream() : java.util.stream.Stream.empty())
                .filter(item -> item.getProduct() != null)
                .collect(java.util.stream.Collectors.groupingBy(
                        item -> item.getProduct().getName(),
                        java.util.stream.Collectors.summingInt(OrderItem::getQuantity)
                ))
                .entrySet().stream()
                .max(java.util.Map.Entry.comparingByValue())
                .map(e -> e.getKey() + " (" + e.getValue() + " SP)")
                .orElse("Chưa có dữ liệu");

        // 4. Tìm nhân viên bán xuất sắc nhất (GroupingBy tên nhân viên -> Sum tổng tiền hóa đơn)
        String topStaff = orders.stream()
                .filter(o -> o.getStaff() != null)
                .collect(java.util.stream.Collectors.groupingBy(
                        o -> o.getStaff().getFullName(),
                        java.util.stream.Collectors.summingDouble(Order::getTotalPrice)
                ))
                .entrySet().stream()
                .max(java.util.Map.Entry.comparingByValue())
                .map(e -> e.getKey() + " (" + String.format("%,.0f", e.getValue()) + " đ)")
                .orElse("Hệ thống / Chưa có");

        resultMap.put("revenue", revenue);
        resultMap.put("orderCount", orderCount);
        resultMap.put("topProduct", topProduct);
        resultMap.put("topStaff", topStaff);

        return resultMap;
    }

    // --- 5. CẬP NHẬT THÔNG TIN CÁ NHÂN ---
    @PostMapping("/profile/update")
    public String updateProfile(@RequestParam String fullName,
                                @RequestParam("avatarFile") MultipartFile file,
                                @AuthenticationPrincipal UserDetails userDetails) throws IOException {
        User admin = userRepository.findByUsername(userDetails.getUsername()).orElseThrow();
        admin.setFullName(fullName);

        if (!file.isEmpty()) {
            Path uploadPath = Paths.get(uploadDir);
            if (!Files.exists(uploadPath)) Files.createDirectories(uploadPath);

            String fileName = "avatar_" + admin.getId() + "_" + file.getOriginalFilename();
            Path filePath = uploadPath.resolve(fileName);
            Files.copy(file.getInputStream(), filePath, StandardCopyOption.REPLACE_EXISTING);
        }
        userRepository.save(admin);
        return "redirect:/admin/dashboard?tab=profile";
    }

    @PostMapping("/notifications/read/{id}")
    @ResponseBody
    public String markNotificationRead(@PathVariable Long id) {
        notificationService.markAsRead(id);
        return "ok";
    }

    @PostMapping("/notifications/read-all")
    @ResponseBody
    public String markAllNotificationsRead(@AuthenticationPrincipal UserDetails userDetails) {
        User admin = userRepository.findByUsername(userDetails.getUsername()).orElseThrow();
        notificationService.markAllAsRead(admin.getId());
        return "ok";
    }

    @GetMapping("/orders/invoice/{id}")
    public ResponseEntity<Resource> downloadInvoice(@PathVariable Long id) {
        Order order = orderRepository.findById(id).orElseThrow();
        if (order.getInvoicePath() == null || order.getInvoicePath().isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        File file = new File(order.getInvoicePath());
        if (!file.exists()) {
            return ResponseEntity.notFound().build();
        }

        FileSystemResource resource = new FileSystemResource(file);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + file.getName())
                .contentType(MediaType.TEXT_PLAIN)
                .body(resource);
    }

    @GetMapping("/chat/messages")
    @ResponseBody
    public List<ChatMessage> getMessages(@AuthenticationPrincipal UserDetails userDetails) {
        User admin = userRepository.findByUsername(userDetails.getUsername()).orElseThrow();
        return chatRepository.findByAdminGroupIdOrderByTimestampAsc(admin.getId());
    }

    @PostMapping("/chat/send")
    @ResponseBody
    public String sendMessage(@RequestParam String receiver,
                              @RequestParam String content,
                              @AuthenticationPrincipal UserDetails userDetails) {
        User admin = userRepository.findByUsername(userDetails.getUsername()).orElseThrow();

        ChatMessage msg = new ChatMessage();
        msg.setSender(userDetails.getUsername());
        msg.setContent(content);
        msg.setReceiver(receiver);
        msg.setAdminGroupId(admin.getId());

        chatRepository.save(msg);
        return "success";
    }

    @GetMapping("/reports/export")
    public ResponseEntity<Resource> exportReportFile(@RequestParam(required = false) String date,
                                                     @RequestParam(required = false) Integer month,
                                                     @RequestParam(required = false) Integer year) {
        StringBuilder sb = new StringBuilder();
        sb.append("==================================================\n");
        sb.append("          BÁO CÁO DOANH THU HỆ THỐNG - SHOPP      \n");
        sb.append("==================================================\n");

        List<Order> filteredOrders = orderRepository.findAllByOrderByOrderDateDesc();
        double total = 0.0;

        if (date != null && !date.isEmpty()) {
            sb.append("Hình thức kết xuất: Theo ngày [ ").append(date).append(" ]\n");
            filteredOrders = filteredOrders.stream()
                    .filter(o -> o.getOrderDate().toLocalDate().toString().equals(date)).toList();
        } else if (month != null && year != null) {
            sb.append("Hình thức kết xuất: Theo Tháng ").append(month).append(" / Năm ").append(year).append("\n");
            filteredOrders = filteredOrders.stream()
                    .filter(o -> o.getOrderDate().getMonthValue() == month && o.getOrderDate().getYear() == year).toList();
        }

        sb.append("Tổng số lượng giao dịch: ").append(filteredOrders.size()).append(" hóa đơn\n");
        sb.append("--------------------------------------------------\n");
        sb.append(String.format("%-10s | %-16s | %-18s | %-15s\n", "Mã Đơn", "Thời Gian", "Nhân Viên Lập", "Doanh Thu"));
        sb.append("--------------------------------------------------\n");

        for (Order o : filteredOrders) {
            String staffName = (o.getStaff() != null) ? o.getStaff().getFullName() : "Hệ thống tự động";
            String timeStr = o.getOrderDate().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"));
            sb.append(String.format("#%-9d | %-16s | %-18s | %,-12.0f đ\n", o.getId(), timeStr, staffName, o.getTotalPrice()));
            total += o.getTotalPrice();
        }

        sb.append("--------------------------------------------------\n");
        sb.append(String.format("TỔNG DOANH THU THU VỀ CHỐT SỔ: %,.0f đ\n", total));
        sb.append("==================================================\n");

        // Chuyển chuỗi văn bản thành luồng tải xuống dữ liệu byte
        byte[] dataBytes = sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        org.springframework.core.io.ByteArrayResource resource = new org.springframework.core.io.ByteArrayResource(dataBytes);
        String fileName = "BaoCao_DoanhThu_" + System.currentTimeMillis() + ".txt";

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + fileName)
                .contentType(MediaType.TEXT_PLAIN)
                .body(resource);
    }
}