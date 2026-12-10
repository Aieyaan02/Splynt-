package com.aieyaan.splynt.restock;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import com.aieyaan.splynt.common.PageResult;

@Service
class DamageClaims {
    private static final int MAX_PHOTO_BYTES = 1024 * 1024;
    private static final int MAX_PHOTO_EDGE = 1600;
    private static final long MAX_INPUT_PIXELS = 12_000_000L;
    private final JdbcTemplate db;
    private final RestockService restock;

    DamageClaims(JdbcTemplate db, RestockService restock) {
        this.db = db;
        this.restock = restock;
    }

    record Claim(String id, long productId, BigDecimal quantity, String description, String status, int photoCount) {}
    record Photo(String type, byte[] bytes) {}

    @org.springframework.transaction.annotation.Transactional
    public void file(long store, String order, long product, BigDecimal quantity, String description, List<MultipartFile> photos)
            throws IOException {
        var item = restock.deliveredOrder(store, order).items().stream()
                .filter(row -> row.productId() == product).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a product from this order."));
        if (quantity.signum() <= 0 || quantity.scale() > 6 || quantity.precision() > 14 || quantity.compareTo(item.quantity()) > 0
                || description.isBlank() || description.length() > 1000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a valid quantity and a description.");
        }
        if (photos.isEmpty() || photos.size() > 3) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Attach one to three photos.");
        }
        var evidence = new java.util.ArrayList<Photo>();
        for (var photo : photos) evidence.add(validatePhoto(photo));
        String id = UUID.randomUUID().toString();
        try {
            db.update("""
                insert into restock_damage_claims(id,order_id,product_id,quantity,description)
                values (?,?,?,?,?)
                """, id, order, product, quantity, description.strip());
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A damage claim already exists for this product on this order.");
        }
        for (int index = 0; index < evidence.size(); index++) {
            var photo = evidence.get(index);
            db.update("insert into restock_damage_photos(claim_id,position,photo_type,photo) values (?,?,?,?)",
                    id, index + 1, photo.type(), Base64.getEncoder().encodeToString(photo.bytes()));
        }
    }

    private Photo validatePhoto(MultipartFile photo) throws IOException {
        if (photo.isEmpty() || photo.getSize() > MAX_PHOTO_BYTES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Attach a JPEG or PNG photo up to 1 MB.");
        }
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(photo.getBytes()))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw invalidPhoto();
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                String format = switch (reader.getFormatName().toLowerCase(java.util.Locale.ROOT)) {
                    case "jpeg" -> "jpeg";
                    case "png" -> "png";
                    default -> throw invalidPhoto();
                };
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width < 1 || height < 1 || (long) width * height > MAX_INPUT_PIXELS) throw invalidPhoto();
                int step = Math.ceilDiv(Math.max(width, height), MAX_PHOTO_EDGE);
                var params = reader.getDefaultReadParam();
                params.setSourceSubsampling(step, step, 0, 0);
                BufferedImage decoded = reader.read(0, params);
                // Encode pixels only. Keep neither original metadata nor bytes outside the image.
                var cleaned = new ByteArrayOutputStream();
                if (!ImageIO.write(decoded, format, cleaned)) throw invalidPhoto();
                if (cleaned.size() > MAX_PHOTO_BYTES) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Attach a smaller photo or save it as a JPEG.");
                }
                return new Photo("image/" + format, cleaned.toByteArray());
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException ex) {
            throw invalidPhoto();
        }
    }

    PageResult<Claim> list(String order, Long store, int page, int size) {
        if (page < 0 || page > 100_000 || size < 1 || size > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page must be non-negative and size must be 1–100.");
        String storeClause = store == null ? "" : " and r.store_id=?";
        Object[] filterArgs = store == null ? new Object[]{order} : new Object[]{order, store};
        Object[] pageArgs = java.util.Arrays.copyOf(filterArgs, filterArgs.length + 2);
        pageArgs[filterArgs.length] = size;
        pageArgs[filterArgs.length + 1] = page * size;
        var items = db.query("""
            select c.id,c.product_id,c.quantity,c.description,c.status,
                   (select count(*) from restock_damage_photos p where p.claim_id=c.id) as photo_count
              from restock_damage_claims c
              join restock_requests r on r.id=c.order_id
            where r.id=?
            """ + storeClause + " order by c.product_id,c.id limit ? offset ?",
                (rs, index) -> new Claim(rs.getString("id"), rs.getLong("product_id"), rs.getBigDecimal("quantity"),
                        rs.getString("description"), rs.getString("status"), rs.getInt("photo_count")),
                pageArgs);
        long total = db.queryForObject("select count(*) from restock_damage_claims c join restock_requests r on r.id=c.order_id where r.id=?" + storeClause,
                Long.class, filterArgs);
        return PageResult.of(items, page, size, total);
    }

    Photo photo(String id, int position) {
        return db.query("select photo_type,photo from restock_damage_photos where claim_id=? and position=?",
                (rs, index) -> new Photo(rs.getString("photo_type"), Base64.getDecoder().decode(rs.getString("photo"))), id, position)
                .stream().findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    void review(String id, boolean approve) {
        int updated = db.update("update restock_damage_claims set status=? where id=? and status='PENDING'",
                approve ? "APPROVED" : "REJECTED", id);
        if (updated != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "This claim is unavailable or already reviewed.");
    }

    private static ResponseStatusException invalidPhoto() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Attach a readable JPEG or PNG photo.");
    }
}
