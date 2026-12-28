package com.wedu.exam_creation.draft.domain.payload;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class UpdateChaptersPayload {
    private String draftId;
    private String userId;
    private List<UpdateParam> add;
    private List<String> del;
}
