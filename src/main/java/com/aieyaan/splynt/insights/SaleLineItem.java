package com.aieyaan.splynt.insights;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
@Entity @Table(name="sale_line_items", uniqueConstraints=@UniqueConstraint(columnNames={"store_id","order_id","line_id"}))
public class SaleLineItem {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(name="store_id",nullable=false) private Long storeId;
 @Column(name="product_id") private Long productId;
 @Column(name="order_id",nullable=false,length=64) private String orderId;
 @Column(name="line_id",nullable=false,length=64) private String lineId;
 @Column(name="clover_item_id",length=64) private String cloverItemId;
 @Column(name="item_name_snapshot",length=512) private String itemNameSnapshot;
 @Column(name="sku_snapshot",length=127) private String skuSnapshot;
 @Column(name="unit_price_cents_snapshot") private Long unitPriceCentsSnapshot;
 @Column(nullable=false,precision=18,scale=3) private BigDecimal quantity;
 @Column(name="quantity_unit",length=64) private String quantityUnit;
 @Column(name="sold_at",nullable=false) private OffsetDateTime soldAt;
 protected SaleLineItem() {}
 public SaleLineItem(Long store,Long product,String order,String line,String item,String name,String sku,Long cents,BigDecimal qty,String unit,OffsetDateTime at) {
 storeId=store;productId=product;orderId=order;lineId=line;cloverItemId=item;itemNameSnapshot=name;skuSnapshot=sku;unitPriceCentsSnapshot=cents;quantity=qty;quantityUnit=unit;soldAt=at;
 }
 public Long getProductId(){return productId;}
 public String getItemNameSnapshot(){return itemNameSnapshot;}
 public String getSkuSnapshot(){return skuSnapshot;}
 public Long getUnitPriceCentsSnapshot(){return unitPriceCentsSnapshot;}
 public BigDecimal getQuantity(){return quantity;}
 public OffsetDateTime getSoldAt(){return soldAt;}
 public String getQuantityUnit(){return quantityUnit;}
}
