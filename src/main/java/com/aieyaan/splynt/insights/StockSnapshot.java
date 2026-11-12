package com.aieyaan.splynt.insights;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
@Entity @Table(name="stock_snapshots",uniqueConstraints=@UniqueConstraint(columnNames={"store_id","product_id","snapshot_date"}))
public class StockSnapshot {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(name="store_id",nullable=false) private Long storeId;
 @Column(name="product_id",nullable=false) private Long productId;
 @Column(precision=18,scale=6) private BigDecimal quantity;
 @Column(name="snapshot_date",nullable=false) private LocalDate snapshotDate;
 protected StockSnapshot() {}
 public StockSnapshot(Long store,Long product,BigDecimal qty,LocalDate date){storeId=store;productId=product;quantity=qty;snapshotDate=date;}
 public Long getProductId(){return productId;}
 public BigDecimal getQuantity(){return quantity;}
 public LocalDate getSnapshotDate(){return snapshotDate;}
}
