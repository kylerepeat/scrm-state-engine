package com.scrm.fsm.service;

import com.scrm.fsm.domain.InstanceEvent;
import com.scrm.fsm.repo.InstanceEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * 幂等服务。对 (instance_id, event_id) 唯一键的访问统一收敛到这里,
 * 并使用 REQUIRES_NEW 独立事务, 使"事件登记"与"状态机主流程"在事务上解耦。
 *
 * <ul>
 *   <li>已落终态(ACCEPTED/REJECTED)的事件再次到来 -> 判定重复, 返回首次原始结果</li>
 *   <li>仅停留在 PROCESSING(上次处理回滚的僵尸占位) -> 允许复活重试</li>
 *   <li>全新事件 -> 插入 PROCESSING 占位, 获得处理权</li>
 * </ul>
 */
@Service
public class IdempotencyService {

    private final InstanceEventRepository eventRepo;

    public IdempotencyService(InstanceEventRepository eventRepo) {
        this.eventRepo = eventRepo;
    }

    /** 只返回已处理终态的记录; PROCESSING 占位不算"已处理"。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public Optional<InstanceEvent> findProcessed(String instanceId, String eventId) {
        return eventRepo.findByIdempotentKey(instanceId, eventId)
                .filter(e -> !"PROCESSING".equals(e.getResultStatus()));
    }

    /**
     * 在独立事务中登记/复活事件。
     *
     * @return true=获得处理权(首次插入或复活僵尸行); false=命中已终态记录(重复投递)
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean tryRegister(InstanceEvent event) {
        return eventRepo.registerProcessing(event) == 1;
    }
}
