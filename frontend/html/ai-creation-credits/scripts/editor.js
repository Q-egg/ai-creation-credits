// 资产详情与独立创作页共用画布、编辑器和图片查看器。
export const editorMarkup = /* HTML */ `<main>
    <div class="workspace">
      <div class="desk">
        <div class="stage">
          <div class="latest">
            <div class="original">
              <img alt="" style="" src="/imgs/redesign/snow-lake.webp" />
              <div>
                <p id="lastPrompt"></p>
                <time id="when"></time>
              </div>
            </div>
            <button type="button" id="fresh">
              <svg
                width="18"
                height="18"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                stroke-width="1.8"
                stroke-linecap="round"
                stroke-linejoin="round"
              >
                <path d="M15 5l-7 7 7 7" /></svg
              >返回创作页
            </button>
          </div>
          <div id="previews"></div>
          <div class="photo-tools">
            <div>
              <button type="button" id="reuse">
                <svg
                  width="19"
                  height="19"
                  viewBox="0 0 24 24"
                  fill="none"
                  stroke="currentColor"
                  stroke-width="1.8"
                  stroke-linecap="round"
                  stroke-linejoin="round"
                >
                  <path
                    d="m14.9 5.2 3.9 3.9m-3.25-4.55 1.12-1.1a2.14 2.14 0 0 1 3.02 0l.87.87a2.14 2.14 0 0 1 0 3.02L10.1 17.77l-5.1 1.16 1.16-5.1L15.55 4.55Z"
                  />
                  <path d="M13.5 20.9h7.35" /></svg
                >重新编辑</button
              ><button type="button" id="again">
                <svg
                  width="19"
                  height="19"
                  viewBox="0 0 24 24"
                  fill="none"
                  stroke="currentColor"
                  stroke-width="1.8"
                  stroke-linecap="round"
                  stroke-linejoin="round"
                >
                  <path
                    d="M4.5 8.6a8.2 8.2 0 0 1 13.6-2.3l2.4 2.5m0-5.4v5.4h-5.4M19.5 15.4a8.2 8.2 0 0 1-13.6 2.3l-2.4-2.5m0 5.4v-5.4h5.4"
                  /></svg
                >再次生成
              </button>
            </div>
            <div>
              <button type="button" id="publishResult" hidden>发布</button>
              <button type="button" id="star" aria-label="收藏" title="收藏">
                <svg
                  width="22"
                  height="22"
                  viewBox="0 0 24 24"
                  fill="none"
                  stroke="currentColor"
                  stroke-width="1.8"
                  stroke-linecap="round"
                  stroke-linejoin="round"
                >
                  <path
                    d="M12 20.33C9.6 18.77 2.64 14.45 2.64 8.93a5.26 5.26 0 0 1 9.36-3.2 5.26 5.26 0 0 1 9.36 3.2c0 5.52-6.94 9.84-9.36 11.4Z"
                  />
                </svg></button
              ><button type="button" id="get" aria-label="下载图片" title="下载图片">
                <svg
                  width="22"
                  height="22"
                  viewBox="0 0 24 24"
                  fill="none"
                  stroke="currentColor"
                  stroke-width="1.8"
                  stroke-linecap="round"
                  stroke-linejoin="round"
                >
                  <path
                    d="M12 3v12m-5-5 5 5 5-5M3.5 15.8v2.5a2.1 2.1 0 0 0 2.1 2.1h12.8a2.1 2.1 0 0 0 2.1-2.1v-2.5"
                  />
                </svg></button
              ><button type="button" id="more" aria-label="更多操作" title="更多操作">
                <svg
                  width="22"
                  height="22"
                  viewBox="0 0 24 24"
                  fill="none"
                  stroke="currentColor"
                  stroke-width="1.8"
                  stroke-linecap="round"
                  stroke-linejoin="round"
                >
                  <g stroke="none" fill="currentColor">
                    <circle cx="5" cy="12" r="1.55" />
                    <circle cx="12" cy="12" r="1.55" />
                    <circle cx="19" cy="12" r="1.55" />
                  </g>
                </svg>
              </button>
            </div>
          </div>
        </div>
        <section class="compose" aria-label="创作输入">
          <div class="typing">
            <div id="refs"></div>
            <textarea
              id="words"
              aria-label="提示词"
              placeholder="描述你想生成的画面，也可以添加参考图"
              rows="2"
            ></textarea
            ><span id="length"></span>
          </div>
          <div class="options">
            <button type="button" id="addRef">
              <svg
                width="20"
                height="20"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                stroke-width="1.8"
                stroke-linecap="round"
                stroke-linejoin="round"
              >
                <path
                  d="M12.6 3.2H7.8c-3.12 0-4.65 1.53-4.65 4.65v8.35c0 3.12 1.53 4.65 4.65 4.65h8.35c3.12 0 4.65-1.53 4.65-4.65v-4.8"
                />
                <circle cx="8.6" cy="8.9" stroke="none" fill="currentColor" r="1.3" />
                <path
                  d="M3.6 17.5 7 14.2a2 2 0 0 1 2.8 0l1.48 1.47 3.48-3.5a2.02 2.02 0 0 1 2.82 0l3.16 3.22M18.7 2v6.2M15.6 5.1h6.2"
                /></svg
              ><span>参考图</span></button
            ><input type="file" hidden id="file" multiple accept="image/jpeg,image/png,image/webp" />
            <i></i>
            <button id="model" aria-label="选择模型">
              <b>Normal</b
              ><svg
                width="15"
                height="15"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                stroke-width="2"
                stroke-linecap="round"
                stroke-linejoin="round"
              >
                <path d="m6.5 9.3 5.5 5.5 5.5-5.5" />
              </svg>
            </button>
            <button id="settings" aria-label="生成参数" aria-expanded="false">
              <svg
                width="19"
                height="19"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                stroke-width="1.8"
                stroke-linecap="round"
                stroke-linejoin="round"
              >
                <path d="M2.8 7h4m5 0h9.4M2.8 17h9.4m5 0h4" />
                <circle cx="9.3" cy="7" r="2.5" />
                <circle cx="14.7" cy="17" r="2.5" /></svg
              ><span id="summary"></span
              ><svg
                width="15"
                height="15"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                stroke-width="2"
                stroke-linecap="round"
                stroke-linejoin="round"
              >
                <path d="m6.5 9.3 5.5 5.5 5.5-5.5" />
              </svg>
            </button>
            <div class="calculate">
              <span id="cost">预计 <b id="total"></b> 点</span><button id="generate">生成图片</button>
            </div>
          </div>
        </section>
      </div>
    </div>
    <aside id="album" aria-label="创作记录和灵感">
      <div class="record-head">
        <button id="rec" aria-pressed="true">创作记录</button
        ><button id="insp" aria-pressed="false">灵感推荐</button
        ><button type="button" id="search" aria-label="搜索" title="搜索">
          <svg
            width="20"
            height="20"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="1.8"
            stroke-linecap="round"
            stroke-linejoin="round"
          >
            <circle cx="10.6" cy="10.6" r="7.2" />
            <path d="m16 16 4.7 4.7" />
          </svg></button
        ><button id="backWork">
          <svg
            width="17"
            height="17"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="1.8"
            stroke-linecap="round"
            stroke-linejoin="round"
          >
            <circle cx="12" cy="12" r="9.25" />
            <path d="M12 6.9v5.28l3.6 2.14" /></svg
          >回到上次创作
        </button>
      </div>
      <div class="query" hidden>
        <svg
          width="17"
          height="17"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          stroke-width="1.8"
          stroke-linecap="round"
          stroke-linejoin="round"
        >
          <circle cx="10.6" cy="10.6" r="7.2" />
          <path d="m16 16 4.7 4.7" /></svg
        ><input type="search" placeholder="搜索创作记录" aria-label="搜索创作记录" /><button
          type="button"
          id="endQuery"
          aria-label="关闭搜索"
          title="关闭搜索"
        >
          <svg
            width="16"
            height="16"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="1.8"
            stroke-linecap="round"
            stroke-linejoin="round"
          >
            <path d="M5.6 5.6 18.4 18.4M18.4 5.6 5.6 18.4" />
          </svg>
        </button>
      </div>
      <div id="flow">
        <div id="stream"></div>
        <p id="noMatch" hidden></p>
      </div>
    </aside>
  </main>
  <div class="popover" id="popup" hidden></div>
  <dialog id="detail" aria-labelledby="workName">
    <div class="shade"></div>
    <article class="spread">
      <div class="visual">
        <button id="workImage" aria-label="放大图片"><img id="plate" alt="" /></button>
        <div class="pictureNav">
          <button type="button" id="pageLeft" aria-label="组内上一张" title="组内上一张">
            <svg
              width="22"
              height="22"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
            >
              <path d="M15 5l-7 7 7 7" />
            </svg></button
          ><button type="button" id="pageRight" aria-label="组内下一张" title="组内下一张">
            <svg
              width="22"
              height="22"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
            >
              <path d="m9 5 7 7-7 7" />
            </svg></button
          ><span id="fraction"></span>
        </div>
      </div>
      <div class="captionSide">
        <div class="ownerLine">
          <img alt="" style="" src="/imgs/redesign/snow-lake.webp" />
          <div><b id="where"></b><time id="moment"></time></div>
          <button type="button" id="dismiss" aria-label="关闭详情" title="关闭详情">
            <svg
              width="22"
              height="22"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
            >
              <path d="M5.6 5.6 18.4 18.4M18.4 5.6 5.6 18.4" />
            </svg>
          </button>
        </div>
        <div class="workText">
          <h2 id="workName"></h2>
          <div class="promptHead">
            <h3>提示词</h3>
            <button type="button" id="copyText">
              <svg
                width="16"
                height="16"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                stroke-width="1.8"
                stroke-linecap="round"
                stroke-linejoin="round"
              >
                <rect x="8.2" y="8.2" width="12.8" height="12.8" rx="3" />
                <path d="M15.8 5.4A3 3 0 0 0 12.8 3H6a3 3 0 0 0-3 3v6.8a3 3 0 0 0 2.4 3" /></svg
              >复制
            </button>
          </div>
          <p id="description"></p>
          <div class="workInfo">
            <h3>生成参数</h3>
            <div class="dataLine">
              <span>模型</span><b id="whichModel"></b><span>比例</span><b id="whichRatio"></b>
              <span>画质</span><b id="whichQuality"></b><span>张数</span><b id="whichNumber"></b>
            </div>
          </div>
          <div id="fileMeta">
            <div class="assetAttr">
              <h3>所属项目</h3>
              <button type="button" id="toFolder">
                <svg
                  width="16"
                  height="16"
                  viewBox="0 0 24 24"
                  fill="none"
                  stroke="currentColor"
                  stroke-width="1.8"
                  stroke-linecap="round"
                  stroke-linejoin="round"
                >
                  <path d="M12 4.6v14.8M4.6 12h14.8" /></svg
                >加入项目
              </button>
            </div>
            <div id="linkedFolders"></div>
            <div class="sortTag">
              作品分类
              <button id="changeTag">
                <span></span
                ><svg
                  width="15"
                  height="15"
                  viewBox="0 0 24 24"
                  fill="none"
                  stroke="currentColor"
                  stroke-width="2"
                  stroke-linecap="round"
                  stroke-linejoin="round"
                >
                  <path d="m6.5 9.3 5.5 5.5 5.5-5.5" />
                </svg>
              </button>
            </div>
          </div>
          <div class="groupBox">
            <h3>同组图片</h3>
            <div id="siblings"></div>
          </div>
        </div>
        <div class="storyActions">
          <button type="button" id="bookmark" aria-label="收藏">
            <svg
              width="23"
              height="23"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
            >
              <path
                d="M12 20.33C9.6 18.77 2.64 14.45 2.64 8.93a5.26 5.26 0 0 1 9.36-3.2 5.26 5.26 0 0 1 9.36 3.2c0 5.52-6.94 9.84-9.36 11.4Z"
              /></svg
            ><span aria-live="polite"></span>
          </button>
          <a id="savePhoto" aria-label="下载图片" download title="下载图片"
            ><svg
              width="22"
              height="22"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
            >
              <path
                d="M12 3v12m-5-5 5 5 5-5M3.5 15.8v2.5a2.1 2.1 0 0 0 2.1 2.1h12.8a2.1 2.1 0 0 0 2.1-2.1v-2.5"
              /></svg
          ></a>
          <button type="button" id="asReference" aria-label="用作参考图" title="用作参考图">
            <svg
              width="22"
              height="22"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
            >
              <path
                d="M12.6 3.2H7.8c-3.12 0-4.65 1.53-4.65 4.65v8.35c0 3.12 1.53 4.65 4.65 4.65h8.35c3.12 0 4.65-1.53 4.65-4.65v-4.8"
              />
              <circle cx="8.6" cy="8.9" stroke="none" fill="currentColor" r="1.3" />
              <path
                d="M3.6 17.5 7 14.2a2 2 0 0 1 2.8 0l1.48 1.47 3.48-3.5a2.02 2.02 0 0 1 2.82 0l3.16 3.22M18.7 2v6.2M15.6 5.1h6.2"
              />
            </svg>
          </button>
          <button type="button" id="publishOne" hidden>发布</button>
          <button type="button" id="deleteOne" aria-label="移入回收站" title="移入回收站">
            <svg
              width="22"
              height="22"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
            >
              <path
                d="M2.8 6.4h18.4M9 6.4V4a1 1 0 0 1 1-1h4a1 1 0 0 1 1 1v2.4m-10 .3.92 12.5c.08 1.1.8 1.8 1.9 1.8h8.36c1.1 0 1.82-.7 1.9-1.8L19 6.7M10 10.1v7M14 10.1v7"
              />
            </svg></button
          ><button type="button" id="eraseOne">彻底删除</button
          ><button type="button" id="undoOne">恢复作品</button
          ><button id="startHere" class="primary">继续创作</button>
        </div>
      </div>
    </article>
  </dialog>
  <dialog id="fullscreen" aria-label="查看大图">
    <button type="button" id="closeFull" aria-label="关闭预览" title="关闭预览">
      <svg
        width="24"
        height="24"
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        stroke-width="1.8"
        stroke-linecap="round"
        stroke-linejoin="round"
      >
        <path d="M5.6 5.6 18.4 18.4M18.4 5.6 5.6 18.4" />
      </svg></button
    ><button type="button" id="prev" aria-label="上一张" title="上一张">
      <svg
        width="26"
        height="26"
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        stroke-width="1.8"
        stroke-linecap="round"
        stroke-linejoin="round"
      >
        <path d="M15 5l-7 7 7 7" />
      </svg></button
    ><img alt="作品大图" id="fullPic" /><button type="button" id="next" aria-label="下一张" title="下一张">
      <svg
        width="26"
        height="26"
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        stroke-width="1.8"
        stroke-linecap="round"
        stroke-linejoin="round"
      >
        <path d="m9 5 7 7-7 7" />
      </svg>
    </button>
    <div class="fullTools">
      <span></span
      ><button type="button" id="pickFull">
        <svg
          width="19"
          height="19"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          stroke-width="1.8"
          stroke-linecap="round"
          stroke-linejoin="round"
        >
          <rect x="3.3" y="8.4" width="12.3" height="12.3" rx="3" />
          <path d="M8.4 8.4V6.3a3 3 0 0 1 3-3h6.3a3 3 0 0 1 3 3v6.3a3 3 0 0 1-3 3h-2.1" /></svg
        >用作参考图</button
      ><button type="button" id="downloadFull">
        <svg
          width="19"
          height="19"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          stroke-width="1.8"
          stroke-linecap="round"
          stroke-linejoin="round"
        >
          <path
            d="M12 3v12m-5-5 5 5 5-5M3.5 15.8v2.5a2.1 2.1 0 0 0 2.1 2.1h12.8a2.1 2.1 0 0 0 2.1-2.1v-2.5"
          /></svg
        >下载
      </button>
    </div>
  </dialog>
  <dialog id="panel">
    <div class="dialog-head">
      <h2></h2>
      <button type="button" id="cancel" aria-label="关闭" title="关闭">
        <svg
          width="21"
          height="21"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          stroke-width="1.8"
          stroke-linecap="round"
          stroke-linejoin="round"
        >
          <path d="M5.6 5.6 18.4 18.4M18.4 5.6 5.6 18.4" />
        </svg>
      </button>
    </div>
    <div class="body"></div>
  </dialog>
  <div id="notice" role="status" hidden></div> `;
