package com.aicreationcredits.service;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.AssetBatchDTO;
import com.aicreationcredits.dto.AssetQueryDTO;
import com.aicreationcredits.vo.AssetVO;
import com.aicreationcredits.vo.ProjectCoverVO;

import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.util.List;

public interface AssetService {

    Result<List<ProjectCoverVO>> projectCovers();

    Result<Void> updateAssets(AssetBatchDTO batch);

    StreamingResponseBody downloadAssets(List<String> assetIds);

    Result<List<AssetVO>> getAssets(AssetQueryDTO assetQueryDTO);
}
