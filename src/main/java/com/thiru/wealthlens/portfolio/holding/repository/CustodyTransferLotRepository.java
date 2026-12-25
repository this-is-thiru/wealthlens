package com.thiru.wealthlens.portfolio.holding.repository;

import com.thiru.wealthlens.portfolio.holding.entity.CustodyTransferLotEntity;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CustodyTransferLotRepository extends JpaRepository<CustodyTransferLotEntity, String> {

    List<CustodyTransferLotEntity> findByTransferId(String transferId);

    List<CustodyTransferLotEntity> findByTransferIdIn(Collection<String> transferIds);

    List<CustodyTransferLotEntity> findByDestinationLotIdIn(Collection<String> destinationLotIds);
}
