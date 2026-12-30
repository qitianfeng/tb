package com.tb.trade.repository;

import com.tb.trade.domain.Address;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AddressRepository extends JpaRepository<Address, Long> {
    Optional<Address> findByOrderId(Long orderId);
    Optional<Address> findByOrderNo(String orderNo);
}
