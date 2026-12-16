package com.itxinfei.logistics.service.impl;

import com.itxinfei.logistics.DTO.MemberDTO;
import com.itxinfei.logistics.component.MemberIdentityResolver;
import com.itxinfei.logistics.service.IMemberService;
import org.springframework.stereotype.Service;

@Service
public class MemberServiceImpl implements IMemberService {

    private final MemberIdentityResolver memberIdentityResolver;

    public MemberServiceImpl(MemberIdentityResolver memberIdentityResolver) {
        this.memberIdentityResolver = memberIdentityResolver;
    }

    @Override
    public MemberDTO currentMember() {
        return memberIdentityResolver.requireCurrentMember();
    }
}
