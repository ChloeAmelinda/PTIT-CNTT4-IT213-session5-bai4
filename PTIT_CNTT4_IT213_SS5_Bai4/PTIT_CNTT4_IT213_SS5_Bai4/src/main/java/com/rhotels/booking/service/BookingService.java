package com.rhotels.booking.service;

import com.rhotels.booking.dto.RoomCheckRequest;
import com.rhotels.booking.dto.RoomCheckResponse;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

/**
 * Service chứa các Tool nghiệp vụ đặt phòng của khách sạn R-Hotels.
 */
@Service
public class BookingService {

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final Pattern DATE_REGEX = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");

    @Tool(description = "Kiểm tra phòng trống của khách sạn R-Hotels theo loại phòng, ngày nhận phòng và ngày trả phòng.")
    public RoomCheckResponse getRoomAvailability(RoomCheckRequest request) {
        if (request == null) {
            return RoomCheckResponse.failure("Lỗi: Dữ liệu yêu cầu trống.");
        }

        if (request.checkIn() == null || request.checkIn().trim().isEmpty() ||
            request.checkOut() == null || request.checkOut().trim().isEmpty() ||
            request.roomType() == null || request.roomType().trim().isEmpty()) {
            return RoomCheckResponse.failure("Lỗi: Vui lòng cung cấp đầy đủ ngày nhận phòng, ngày trả phòng và loại phòng.");
        }

        String rawCheckIn = request.checkIn().trim();
        String rawCheckOut = request.checkOut().trim();

        if (!DATE_REGEX.matcher(rawCheckIn).matches() || !DATE_REGEX.matcher(rawCheckOut).matches()) {
            return RoomCheckResponse.failure("Lỗi định dạng: Ngày tháng phải tuân theo chuẩn yyyy-MM-dd (ví dụ: 2026-08-19).");
        }

        LocalDate checkInDate, checkOutDate;
        try {
            checkInDate = LocalDate.parse(rawCheckIn, DATE_FORMATTER);
            checkOutDate = LocalDate.parse(rawCheckOut, DATE_FORMATTER);
        } catch (DateTimeParseException ex) {
            return RoomCheckResponse.failure("Lỗi phân tích ngày: Ngày tháng không hợp lệ trong lịch thực tế.");
        }

        if (checkInDate.isBefore(LocalDate.now())) {
            return RoomCheckResponse.failure("Lỗi nghiệp vụ: Ngày nhận phòng không thể trong quá khứ.");
        }

        if (!checkInDate.isBefore(checkOutDate)) {
            return RoomCheckResponse.failure("Lỗi nghiệp vụ: Ngày nhận phòng phải trước ngày trả phòng.");
        }

        long nights = java.time.temporal.ChronoUnit.DAYS.between(checkInDate, checkOutDate);
        boolean isAvailable = !"STANDARD".equalsIgnoreCase(request.roomType().trim());

        if (isAvailable) {
            return RoomCheckResponse.successAvailable(
                    1500000.0,
                    String.format("Còn phòng %s từ %s đến %s (tổng %d đêm). Giá: 1,500,000 VND/đêm.",
                            request.roomType(), checkInDate, checkOutDate, nights)
            );
        } else {
            return RoomCheckResponse.successUnavailable(
                    String.format("Hạng phòng %s từ %s đến %s hiện đã hết phòng.",
                            request.roomType(), checkInDate, checkOutDate)
            );
        }
    }
}
