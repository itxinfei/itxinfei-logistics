package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.DTO.MemberDTO;
import com.itxinfei.logistics.component.MemberIdentityResolver;
import com.itxinfei.logistics.service.CustomerIMemberService;
import org.springframework.stereotype.Service;

@Service
public class CustomerMemberServiceImpl implements CustomerIMemberService {

    private final MemberIdentityResolver memberIdentityResolver;

    public CustomerMemberServiceImpl(MemberIdentityResolver memberIdentityResolver) {
        this.memberIdentityResolver = memberIdentityResolver;
    }

    @Override
    public MemberDTO currentMember() {
        return memberIdentityResolver.requireCurrentMember();
    }
}
