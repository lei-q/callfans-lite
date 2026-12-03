package cn.callfans.mobile.server.config.api.linked;

import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.server.config.api.linked.CircularLinkedList;

import java.util.Collection;
import java.util.Iterator;

/**
 * @描述：循环链表ARM节点实现
 * @創建人： Harman/Kardon
 * @創建時間：2024年06月07日 11:36
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public class ArmLinkedNode extends CircularLinkedList<ArmNodes> {

    public ArmLinkedNode(Collection<ArmNodes> collection) {
        if (collection != null && !collection.isEmpty()) {
            super.size = collection.size();
            Iterator<ArmNodes> iterator = collection.iterator();
            head = new Node<>(iterator.next());
            Node<ArmNodes> tail = head;
            while (iterator.hasNext()) {
                Node<ArmNodes> node = new Node<>(iterator.next());
                tail.setNext(node);
                node.setPrev(tail);
                tail = node;

            }
            tail.setNext(head);
            head.setPrev(tail);
        }
    }

}
