package com.wedu.exam_creation.draft.dto.request;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
// Payload dùng chung cho update chương và bài
public class UpdateDraftDTO {
    List<UpdateParamDTO> add;
    List<String> del;
}
