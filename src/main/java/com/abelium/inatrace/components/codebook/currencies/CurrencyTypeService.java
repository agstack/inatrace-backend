package com.abelium.inatrace.components.codebook.currencies;

import com.abelium.inatrace.api.ApiPaginatedResponse;
import com.abelium.inatrace.components.codebook.currencies.api.ApiCurrencyType;
import com.abelium.inatrace.components.common.BaseService;
import com.abelium.inatrace.components.currencies.CurrencyRateStore;
import com.abelium.inatrace.components.currencies.api.ApiCurrencyTypeRequest;
import com.abelium.inatrace.components.currencies.provider.CurrencyDefinition;
import com.abelium.inatrace.components.currencies.provider.ExchangeRateService;
import com.abelium.inatrace.components.currencies.provider.ExchangeRateSnapshot;
import com.abelium.inatrace.db.entities.codebook.CurrencyType;
import com.abelium.inatrace.tools.PaginationTools;
import com.abelium.inatrace.tools.QueryTools;
import com.abelium.inatrace.tools.SearchTools;
import jakarta.transaction.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.torpedoquery.jakarta.jpa.OnGoingLogicalCondition;
import org.torpedoquery.jakarta.jpa.Torpedo;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class CurrencyTypeService extends BaseService {

    @Autowired
    private ExchangeRateService exchangeRateService;

    @Autowired
    private CurrencyRateStore currencyRateStore;

    public List<ApiCurrencyType> getCurrencyTypeList() {
        List<CurrencyType> currencyTypeList = em.createNamedQuery("CurrencyType.getAllCurrencyTypes", CurrencyType.class).getResultList();
        return CurrencyTypeMapper.toApiCurrencyTypeList(currencyTypeList);
    }

    public ApiPaginatedResponse<ApiCurrencyType> getCurrencyTypeList(Boolean enabled, ApiCurrencyTypeRequest request) {
        return new ApiPaginatedResponse<>(PaginationTools.createPaginatedResponse(em, request, () -> currencyTypeProxy(enabled, request), CurrencyTypeMapper::toApiCurrencyType));
    }

    public CurrencyType getCurrencyType(Long id) {
        return em.find(CurrencyType.class, id);
    }

    public CurrencyType getCurrencyTypeByCode(String code) {
        return em.createNamedQuery("CurrencyType.getCurrencyTypeByCode", CurrencyType.class).setParameter("code", code).getSingleResult();
    }

    @Transactional
    public void updateStatus(Long id, Boolean enabled) {
        CurrencyType currencyType = em.find(CurrencyType.class, id);
        currencyType.setEnabled(enabled);
        if (enabled) {
            updateCurrencies();
        }
    }

    @Transactional
    public void updateCurrencies() {
        List<CurrencyDefinition> definitions = exchangeRateService.fetchCurrencies();
        for (CurrencyDefinition definition : definitions) {
            if (definition == null || !definition.isValid()) {
                continue;
            }
            if (findCurrencyTypeByCode(definition.getCode()) == null) {
                CurrencyType currencyType = new CurrencyType();
                currencyType.setCode(definition.getCode());
                currencyType.setLabel(definition.getLabel());
                currencyType.setEnabled(Boolean.FALSE);
                em.persist(currencyType);
            }
        }

        List<String> enabled = getEnabledCurrencyCodes();
        ExchangeRateSnapshot snapshot = exchangeRateService.fetchLatest(new LinkedHashSet<>(enabled));
        currencyRateStore.persist(snapshot, enabled);
    }

    public List<String> getEnabledCurrencyCodes() {
        return em.createNamedQuery("CurrencyType.getEnabledCurrencyTypes", CurrencyType.class).getResultList().stream().map(CurrencyType::getCode).collect(
                Collectors.toList());
    }

    private CurrencyType findCurrencyTypeByCode(String code) {
        return em.createNamedQuery("CurrencyType.getCurrencyTypeByCode", CurrencyType.class)
                .setParameter("code", code)
                .setMaxResults(1)
                .getResultList()
                .stream()
                .findFirst()
                .orElse(null);
    }

    private CurrencyType currencyTypeProxy(Boolean enabled, ApiCurrencyTypeRequest request) {
        CurrencyType currencyTypeProxy = Torpedo.from(CurrencyType.class);

        OnGoingLogicalCondition condition = Torpedo.condition();

        if (enabled != null) {
            condition = condition.and(currencyTypeProxy.getEnabled()).eq(enabled);
        }

        if (request.getQuery() != null) {
            OnGoingLogicalCondition codeLikeQuery = Torpedo.condition(SearchTools.normalized(currencyTypeProxy.getCode())).like().any(SearchTools.normalize(request.getQuery()));
            OnGoingLogicalCondition labelLikeQuery = Torpedo.condition(SearchTools.normalized(currencyTypeProxy.getLabel())).like().any(SearchTools.normalize(request.getQuery()));
            condition = condition.and(codeLikeQuery.or(labelLikeQuery));
        }

        Torpedo.where(condition);

        switch (request.sortBy) {
            case "code":
                QueryTools.orderBy(request.sort, currencyTypeProxy.getCode());
                break;
            case "label":
                QueryTools.orderBy(request.sort, currencyTypeProxy.getLabel());
                break;
        }

        return currencyTypeProxy;
    }
}
